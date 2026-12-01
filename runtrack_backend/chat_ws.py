from datetime import datetime, timedelta, timezone
from typing import Iterable, Optional

from fastapi import APIRouter, Depends, HTTPException, Query, WebSocket, WebSocketDisconnect
from sqlalchemy import and_, or_
from sqlalchemy.orm import Session

from auth import decode_token_payload, is_token_revoked
from database import get_db
from models import ChatMessageDB, ClubMemberDB, FriendshipDB, UserDB, UserProfileDB
from schemas import ChatMessageResponse
from services import VN_TZ, ensure_utc

router = APIRouter(tags=["Chat WebSocket"])


class ConnectionManager:
    """Quản lý kết nối WebSocket đa thiết bị theo user_id."""

    def __init__(self) -> None:
        self.active_connections: dict[int, set[WebSocket]] = {}

    async def connect(self, user_id: int, websocket: WebSocket) -> None:
        await websocket.accept()
        self.active_connections.setdefault(user_id, set()).add(websocket)

    def disconnect(self, user_id: int, websocket: WebSocket) -> bool:
        sockets = self.active_connections.get(user_id)
        if not sockets:
            return False
        sockets.discard(websocket)
        if not sockets:
            del self.active_connections[user_id]
            return True
        return False

    def is_online(self, user_id: int) -> bool:
        return bool(self.active_connections.get(user_id))

    async def send_to_user(self, user_id: int, payload: dict) -> None:
        dead: list[WebSocket] = []
        for ws in list(self.active_connections.get(user_id, set())):
            try:
                await ws.send_json(payload)
            except Exception:
                dead.append(ws)
        for ws in dead:
            self.disconnect(user_id, ws)

    async def send_to_users(self, user_ids: Iterable[int], payload: dict) -> None:
        for uid in set(user_ids):
            await self.send_to_user(uid, payload)


chat_manager = ConnectionManager()


def format_chat_time(dt: Optional[datetime]) -> str:
    if not dt:
        return ""
    dt_vn = ensure_utc(dt).astimezone(VN_TZ)
    now_vn = datetime.now(timezone.utc).astimezone(VN_TZ)
    if dt_vn.date() == now_vn.date():
        return dt_vn.strftime("%H:%M")
    if dt_vn.date() == (now_vn - timedelta(days=1)).date():
        return "HÔM QUA"
    return dt_vn.strftime("%d/%m")


def check_are_friends(user1_id: int, user2_id: int, db: Session) -> bool:
    cond = or_(
        and_(FriendshipDB.requester_id == user1_id, FriendshipDB.addressee_id == user2_id),
        and_(FriendshipDB.requester_id == user2_id, FriendshipDB.addressee_id == user1_id),
    )
    return db.query(FriendshipDB).filter(FriendshipDB.status == "accepted", cond).first() is not None


def check_is_club_member(user_id: int, club_id: int, db: Session) -> bool:
    return db.query(ClubMemberDB).filter(ClubMemberDB.club_id == club_id, ClubMemberDB.user_id == user_id).first() is not None


def get_friend_ids(user_id: int, db: Session) -> list[int]:
    cond = or_(FriendshipDB.requester_id == user_id, FriendshipDB.addressee_id == user_id)
    rows = db.query(FriendshipDB).filter(FriendshipDB.status == "accepted", cond).all()
    return [r.addressee_id if r.requester_id == user_id else r.requester_id for r in rows]


def get_conversation_participants(conversation_id: str, db: Session) -> list[int]:
    if conversation_id.startswith("dm_"):
        parts = conversation_id.removeprefix("dm_").split("_")
        if len(parts) == 2 and parts[0].isdigit() and parts[1].isdigit():
            return [int(parts[0]), int(parts[1])]
        return []
    if conversation_id.startswith("club_"):
        raw_cid = conversation_id.removeprefix("club_")
        if not raw_cid.isdigit():
            return []
        rows = db.query(ClubMemberDB.user_id).filter(ClubMemberDB.club_id == int(raw_cid)).all()
        return [row[0] for row in rows]
    return []


def get_user_display_info(user: UserDB, db: Session) -> tuple[str, Optional[str]]:
    profile = db.query(UserProfileDB).filter(UserProfileDB.user_id == user.id).first()
    name = profile.full_name if (profile and profile.full_name) else user.email.split("@")[0]
    avatar = getattr(user, "avatar_url", None) or (profile.avatar_url if profile else None)
    return name, avatar


def build_message_payload(
    msg: ChatMessageDB,
    sender_name: str,
    sender_avatar: Optional[str],
    target_user_id: int,
) -> dict:
    return ChatMessageResponse(
        id=str(msg.id),
        conversation_id=msg.conversation_id,
        sender_id=msg.sender_id,
        sender_name=sender_name,
        receiver_id=msg.receiver_id,
        club_id=msg.club_id,
        content=msg.content,
        created_at=msg.created_at.isoformat() if msg.created_at else "",
        is_from_me=(msg.sender_id == target_user_id),
        time=format_chat_time(msg.created_at),
        sender_avatar_url=sender_avatar,
    ).model_dump()


async def broadcast_new_message(msg: ChatMessageDB, sender_name: str, sender_avatar: Optional[str], db: Session) -> None:
    target_ids = set(get_conversation_participants(msg.conversation_id, db)) | {msg.sender_id}
    for uid in target_ids:
        payload = {
            "type": "new_message",
            "conversation_id": msg.conversation_id,
            "message": build_message_payload(msg, sender_name, sender_avatar, uid),
        }
        await chat_manager.send_to_user(uid, payload)


async def broadcast_read_receipt(conversation_id: str, reader_id: int, db: Session) -> None:
    others = [uid for uid in get_conversation_participants(conversation_id, db) if uid != reader_id]
    payload = {"type": "read_receipt", "conversation_id": conversation_id, "reader_id": reader_id}
    await chat_manager.send_to_users(others, payload)


def mark_conversation_read(conversation_id: str, reader_id: int, db: Session) -> int:
    updated = (
        db.query(ChatMessageDB)
        .filter(
            ChatMessageDB.conversation_id == conversation_id,
            ChatMessageDB.sender_id != reader_id,
            ChatMessageDB.is_read == False,
        )
        .update({"is_read": True}, synchronize_session=False)
    )
    db.commit()
    return updated


def _authenticate_ws_token(token: Optional[str], db: Session) -> Optional[UserDB]:
    if not token or is_token_revoked(token, db):
        return None
    try:
        payload = decode_token_payload(token)
    except HTTPException:
        return None
    return db.query(UserDB).filter(UserDB.email == payload["sub"]).first()


def _resolve_ws_target(user_id: int, data: dict) -> tuple[Optional[str], Optional[int], Optional[int]]:
    conv_id, receiver_id, club_id = data.get("conversation_id"), data.get("receiver_id"), data.get("club_id")
    if not conv_id:
        if receiver_id is not None:
            low, high = sorted([user_id, int(receiver_id)])
            return f"dm_{low}_{high}", int(receiver_id), None
        if club_id is not None:
            return f"club_{int(club_id)}", None, int(club_id)
        return None, None, None
    if conv_id.startswith("dm_") and receiver_id is None:
        parts = conv_id.removeprefix("dm_").split("_")
        if len(parts) == 2 and parts[0].isdigit() and parts[1].isdigit():
            u1, u2 = int(parts[0]), int(parts[1])
            receiver_id = u2 if u1 == user_id else u1
    elif conv_id.startswith("club_") and club_id is None:
        raw_cid = conv_id.removeprefix("club_")
        club_id = int(raw_cid) if raw_cid.isdigit() else None
    return conv_id, receiver_id, club_id


def _validate_send_permission(user_id: int, conv_id: str, club_id: Optional[int], db: Session) -> Optional[str]:
    if conv_id.startswith("dm_"):
        participants = get_conversation_participants(conv_id, db)
        if len(participants) != 2 or user_id not in participants:
            return "Không có quyền truy cập hội thoại này"
        peer_id = participants[1] if participants[0] == user_id else participants[0]
        return None if check_are_friends(user_id, peer_id, db) else "Hai người chưa kết bạn nên không thể nhắn tin"
    if conv_id.startswith("club_") and club_id is not None:
        return None if check_is_club_member(user_id, club_id, db) else "Bạn chưa tham gia câu lạc bộ này"
    return "Định dạng conversation_id không hợp lệ"


async def _handle_ws_message(user: UserDB, data: dict, db: Session, websocket: WebSocket) -> None:
    content = str(data.get("content") or "").strip()
    if not content:
        await websocket.send_json({"type": "error", "detail": "Nội dung tin nhắn không được trống"})
        return
    conv_id, receiver_id, club_id = _resolve_ws_target(user.id, data)
    if not conv_id:
        await websocket.send_json({"type": "error", "detail": "Thiếu conversation_id, receiver_id hoặc club_id"})
        return
    err = _validate_send_permission(user.id, conv_id, club_id, db)
    if err:
        await websocket.send_json({"type": "error", "detail": err})
        return
    new_msg = ChatMessageDB(
        conversation_id=conv_id,
        sender_id=user.id,
        receiver_id=receiver_id,
        club_id=club_id,
        content=content,
        created_at=datetime.now(timezone.utc).replace(tzinfo=None),
        is_read=False,
    )
    db.add(new_msg)
    db.commit()
    db.refresh(new_msg)
    sender_name, sender_avatar = get_user_display_info(user, db)
    await broadcast_new_message(new_msg, sender_name, sender_avatar, db)


async def _handle_ws_typing(user: UserDB, data: dict, db: Session) -> None:
    conv_id = str(data.get("conversation_id") or "").strip()
    participants = get_conversation_participants(conv_id, db)
    if user.id not in participants:
        return
    user_name, _ = get_user_display_info(user, db)
    others = [uid for uid in participants if uid != user.id]
    await chat_manager.send_to_users(
        others,
        {
            "type": "typing",
            "conversation_id": conv_id,
            "user_id": user.id,
            "user_name": user_name,
            "is_typing": bool(data.get("is_typing")),
        },
    )


async def _handle_ws_read(user: UserDB, data: dict, db: Session) -> None:
    conv_id = str(data.get("conversation_id") or "").strip()
    if conv_id:
        mark_conversation_read(conv_id, user.id, db)
        await broadcast_read_receipt(conv_id, user.id, db)


async def _dispatch_ws_event(user: UserDB, data: dict, db: Session, websocket: WebSocket) -> None:
    event_type = data.get("type")
    if event_type == "message":
        await _handle_ws_message(user, data, db, websocket)
    elif event_type == "typing":
        await _handle_ws_typing(user, data, db)
    elif event_type == "read":
        await _handle_ws_read(user, data, db)


@router.websocket("/ws/chat")
async def chat_websocket(
    websocket: WebSocket,
    token: Optional[str] = Query(default=None),
    db: Session = Depends(get_db),
) -> None:
    """WebSocket chat thời gian thực: tin nhắn, trạng thái gõ, đã đọc và online presence."""
    user = _authenticate_ws_token(token, db)
    if not user:
        await websocket.close(code=4001)
        return

    await chat_manager.connect(user.id, websocket)
    await chat_manager.send_to_users(
        get_friend_ids(user.id, db),
        {"type": "presence", "user_id": user.id, "is_online": True},
    )
    try:
        while True:
            data = await websocket.receive_json()
            if isinstance(data, dict):
                await _dispatch_ws_event(user, data, db, websocket)
    except (WebSocketDisconnect, RuntimeError):
        pass
    finally:
        if chat_manager.disconnect(user.id, websocket):
            await chat_manager.send_to_users(
                get_friend_ids(user.id, db),
                {"type": "presence", "user_id": user.id, "is_online": False},
            )
