import pytest
from fastapi import WebSocketDisconnect

from auth import create_access_token, get_password_hash
from chat_ws import chat_manager
from models import ChatMessageDB, ClubDB, ClubMemberDB, FriendshipDB, UserDB, UserProfileDB


@pytest.fixture(autouse=True)
def _reset_ws_manager():
    chat_manager.active_connections.clear()
    yield
    chat_manager.active_connections.clear()


def _create_user(db_session, email: str, full_name: str, secret: str = "Pass@123") -> UserDB:
    user = UserDB(email=email, password_hash=get_password_hash(secret), role="user")
    db_session.add(user)
    db_session.commit()
    db_session.refresh(user)
    db_session.add(UserProfileDB(user_id=user.id, full_name=full_name))
    db_session.commit()
    return user


def _make_friends(db_session, u1: UserDB, u2: UserDB) -> str:
    db_session.add(FriendshipDB(requester_id=u1.id, addressee_id=u2.id, status="accepted"))
    db_session.commit()
    low, high = sorted([u1.id, u2.id])
    return f"dm_{low}_{high}"


@pytest.fixture()
def ws_actors(db_session):
    alice = _create_user(db_session, "ws.alice@runtrack.vn", "Alice Runner")
    bob = _create_user(db_session, "ws.bob@runtrack.vn", "Bob Runner")
    stranger = _create_user(db_session, "ws.stranger@runtrack.vn", "Stranger Runner")
    conv_id = _make_friends(db_session, alice, bob)
    return {
        "alice": alice,
        "bob": bob,
        "stranger": stranger,
        "conv_id": conv_id,
        "alice_token": create_access_token({"sub": alice.email}),
        "bob_token": create_access_token({"sub": bob.email}),
        "stranger_token": create_access_token({"sub": stranger.email}),
    }


def _assert_ws_rejected_4001(client, url: str) -> None:
    with pytest.raises(WebSocketDisconnect) as exc_info:
        with client.websocket_connect(url) as ws:
            ws.receive_json()
    assert exc_info.value.code == 4001


def test_ws_rejects_missing_invalid_and_revoked_token(client, ws_actors):
    _assert_ws_rejected_4001(client, "/ws/chat")
    _assert_ws_rejected_4001(client, "/ws/chat?token=not.a.valid.jwt")

    token = ws_actors["alice_token"]
    logout_resp = client.post("/auth/logout", headers={"Authorization": f"Bearer {token}"})
    assert logout_resp.status_code == 200
    _assert_ws_rejected_4001(client, f"/ws/chat?token={token}")


def test_ws_presence_online_and_offline(client, ws_actors):
    alice_headers = {"Authorization": f"Bearer {ws_actors['alice_token']}"}
    bob_id = ws_actors["bob"].id
    conv_id = ws_actors["conv_id"]

    with client.websocket_connect(f"/ws/chat?token={ws_actors['alice_token']}") as ws_alice:
        before = client.get("/chat/conversations", headers=alice_headers).json()
        assert next(c for c in before if c["conversation_id"] == conv_id)["is_online"] is False

        with client.websocket_connect(f"/ws/chat?token={ws_actors['bob_token']}"):
            online_evt = ws_alice.receive_json()
            assert online_evt == {"type": "presence", "user_id": bob_id, "is_online": True}

            during = client.get("/chat/conversations", headers=alice_headers).json()
            assert next(c for c in during if c["conversation_id"] == conv_id)["is_online"] is True

        offline_evt = ws_alice.receive_json()
        assert offline_evt == {"type": "presence", "user_id": bob_id, "is_online": False}

        after = client.get("/chat/conversations", headers=alice_headers).json()
        assert next(c for c in after if c["conversation_id"] == conv_id)["is_online"] is False


def test_ws_dm_realtime_message_and_empty_guard(client, db_session, ws_actors):
    alice, bob = ws_actors["alice"], ws_actors["bob"]
    conv_id = ws_actors["conv_id"]

    with client.websocket_connect(f"/ws/chat?token={ws_actors['alice_token']}") as ws_alice:
        with client.websocket_connect(f"/ws/chat?token={ws_actors['bob_token']}") as ws_bob:
            assert ws_alice.receive_json()["type"] == "presence"

            ws_alice.send_json(
                {
                    "type": "message",
                    "conversation_id": conv_id,
                    "receiver_id": bob.id,
                    "content": "Chạy 5K tối nay nhé!",
                }
            )
            alice_evt = ws_alice.receive_json()
            bob_evt = ws_bob.receive_json()

            assert alice_evt["type"] == "new_message"
            assert alice_evt["conversation_id"] == conv_id
            assert alice_evt["message"]["is_from_me"] is True
            assert alice_evt["message"]["content"] == "Chạy 5K tối nay nhé!"
            assert alice_evt["message"]["sender_id"] == alice.id

            assert bob_evt["type"] == "new_message"
            assert bob_evt["conversation_id"] == conv_id
            assert bob_evt["message"]["is_from_me"] is False
            assert bob_evt["message"]["content"] == "Chạy 5K tối nay nhé!"

            ws_alice.send_json({"type": "message", "conversation_id": conv_id, "content": "   "})
            err_evt = ws_alice.receive_json()
            assert err_evt["type"] == "error"

    saved = db_session.query(ChatMessageDB).filter(ChatMessageDB.conversation_id == conv_id).all()
    assert len(saved) == 1
    assert saved[0].sender_id == alice.id
    assert saved[0].receiver_id == bob.id
    assert saved[0].is_read is False


def test_ws_typing_broadcasts_only_to_peer(client, ws_actors):
    alice = ws_actors["alice"]
    conv_id = ws_actors["conv_id"]

    with client.websocket_connect(f"/ws/chat?token={ws_actors['alice_token']}") as ws_alice:
        with client.websocket_connect(f"/ws/chat?token={ws_actors['bob_token']}") as ws_bob:
            assert ws_alice.receive_json()["type"] == "presence"

            ws_alice.send_json({"type": "typing", "conversation_id": conv_id, "is_typing": True})
            start_evt = ws_bob.receive_json()
            assert start_evt == {
                "type": "typing",
                "conversation_id": conv_id,
                "user_id": alice.id,
                "user_name": "Alice Runner",
                "is_typing": True,
            }

            ws_alice.send_json({"type": "typing", "conversation_id": conv_id, "is_typing": False})
            stop_evt = ws_bob.receive_json()
            assert stop_evt["type"] == "typing"
            assert stop_evt["is_typing"] is False

            ws_alice.send_json({"type": "message", "conversation_id": conv_id, "content": ""})
            next_for_alice = ws_alice.receive_json()
            assert next_for_alice["type"] == "error"


def test_ws_and_rest_read_receipts_update_db(client, db_session, ws_actors):
    bob = ws_actors["bob"]
    conv_id = ws_actors["conv_id"]
    bob_headers = {"Authorization": f"Bearer {ws_actors['bob_token']}"}

    assert client.post(f"/chat/conversations/{conv_id}/read").status_code == 401

    with client.websocket_connect(f"/ws/chat?token={ws_actors['alice_token']}") as ws_alice:
        with client.websocket_connect(f"/ws/chat?token={ws_actors['bob_token']}") as ws_bob:
            assert ws_alice.receive_json()["type"] == "presence"

            ws_alice.send_json({"type": "message", "receiver_id": bob.id, "content": "Tin 1"})
            ws_alice.receive_json()
            ws_bob.receive_json()

            ws_bob.send_json({"type": "read", "conversation_id": conv_id})
            ws_receipt = ws_alice.receive_json()
            assert ws_receipt == {
                "type": "read_receipt",
                "conversation_id": conv_id,
                "reader_id": bob.id,
            }
            unread_1 = (
                db_session.query(ChatMessageDB)
                .filter(ChatMessageDB.conversation_id == conv_id, ChatMessageDB.is_read.is_(False))
                .count()
            )
            assert unread_1 == 0

            ws_alice.send_json({"type": "message", "receiver_id": bob.id, "content": "Tin 2"})
            ws_alice.receive_json()
            ws_bob.receive_json()

            rest_resp = client.post(f"/chat/conversations/{conv_id}/read", headers=bob_headers)
            assert rest_resp.status_code == 200
            assert rest_resp.json() == {"updated": 1}
            rest_receipt = ws_alice.receive_json()
            assert rest_receipt == {
                "type": "read_receipt",
                "conversation_id": conv_id,
                "reader_id": bob.id,
            }

            repeat_resp = client.post(f"/chat/conversations/{conv_id}/read", headers=bob_headers)
            assert repeat_resp.status_code == 200
            assert repeat_resp.json() == {"updated": 0}


def test_ws_blocks_non_friend_dm_and_allows_club_members(client, db_session, ws_actors):
    alice, bob = ws_actors["alice"], ws_actors["bob"]
    club = ClubDB(name="WS Runners Club", description="Nhóm chạy WS")
    db_session.add(club)
    db_session.commit()
    db_session.refresh(club)
    db_session.add_all(
        [
            ClubMemberDB(club_id=club.id, user_id=alice.id),
            ClubMemberDB(club_id=club.id, user_id=bob.id),
        ]
    )
    db_session.commit()
    club_conv = f"club_{club.id}"

    with client.websocket_connect(f"/ws/chat?token={ws_actors['stranger_token']}") as ws_stranger:
        ws_stranger.send_json({"type": "message", "receiver_id": alice.id, "content": "Chào lạ"})
        dm_err = ws_stranger.receive_json()
        assert dm_err["type"] == "error"

        ws_stranger.send_json({"type": "message", "club_id": club.id, "content": "Gửi ké CLB"})
        club_err = ws_stranger.receive_json()
        assert club_err["type"] == "error"

    assert db_session.query(ChatMessageDB).count() == 0

    with client.websocket_connect(f"/ws/chat?token={ws_actors['alice_token']}") as ws_alice:
        with client.websocket_connect(f"/ws/chat?token={ws_actors['bob_token']}") as ws_bob:
            assert ws_alice.receive_json()["type"] == "presence"

            ws_alice.send_json({"type": "message", "club_id": club.id, "content": "Họp CLB 6h!"})
            alice_msg = ws_alice.receive_json()
            bob_msg = ws_bob.receive_json()

            assert alice_msg["type"] == "new_message"
            assert alice_msg["conversation_id"] == club_conv
            assert alice_msg["message"]["is_from_me"] is True
            assert alice_msg["message"]["club_id"] == club.id

            assert bob_msg["type"] == "new_message"
            assert bob_msg["conversation_id"] == club_conv
            assert bob_msg["message"]["is_from_me"] is False
            assert bob_msg["message"]["content"] == "Họp CLB 6h!"

    assert db_session.query(ChatMessageDB).filter(ChatMessageDB.club_id == club.id).count() == 1
