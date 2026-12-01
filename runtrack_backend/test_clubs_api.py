from auth import create_access_token, get_password_hash
from models import ActivityDB, ClubDB, ClubMemberDB, FriendshipDB, UserDB, UserProfileDB
from seed import seed_database


def _auth_header(email: str):
    token = create_access_token({"sub": email})
    return {"Authorization": f"Bearer {token}"}


def test_get_my_clubs_and_sorting(client, db_session):
    seed_database(db_session)
    user = db_session.query(UserDB).filter(UserDB.email == "runner1@runtrack.app").first()
    assert user is not None

    headers = _auth_header(user.email)
    res = client.get("/clubs/my", headers=headers)
    assert res.status_code == 200
    data = res.json()
    assert "joined_clubs" in data
    assert "pending_invitations" in data
    assert isinstance(data["joined_clubs"], list)
    assert isinstance(data["pending_invitations"], list)


def test_get_club_detail_real_stats(client, db_session):
    user1 = UserDB(email="c1@test.com", password_hash=get_password_hash("Pass123"))
    user2 = UserDB(email="c2@test.com", password_hash=get_password_hash("Pass123"))
    club = ClubDB(name="CLB Kỷ Lục", description="Chạy đường dài")
    db_session.add_all([user1, user2, club])
    db_session.commit()

    db_session.add_all([
        UserProfileDB(user_id=user1.id, full_name="Runner Một"),
        UserProfileDB(user_id=user2.id, full_name="Runner Hai"),
        ClubMemberDB(club_id=club.id, user_id=user1.id),
        ClubMemberDB(club_id=club.id, user_id=user2.id),
        ActivityDB(user_id=user1.id, distance_km=12.5, duration_seconds=3600),
        ActivityDB(user_id=user2.id, distance_km=18.0, duration_seconds=5000),
    ])
    db_session.commit()

    h = _auth_header(user1.email)
    res = client.get(f"/clubs/{club.id}/detail", headers=h)
    assert res.status_code == 200
    detail = res.json()
    assert detail["club_id"] == club.id
    assert detail["member_count"] == 2
    assert detail["total_distance_km"] == 30.5
    assert detail["is_joined"] is True
    assert len(detail["members"]) == 2


def test_club_invitation_flow(client, db_session):
    u_inviter = UserDB(email="inviter@club.test", password_hash=get_password_hash("Pass123"))
    u_invitee = UserDB(email="invitee@club.test", password_hash=get_password_hash("Pass123"))
    db_session.add_all([u_inviter, u_invitee])
    db_session.commit()

    db_session.add_all([
        UserProfileDB(user_id=u_inviter.id, full_name="Người Mời"),
        UserProfileDB(user_id=u_invitee.id, full_name="Người Nhận"),
        FriendshipDB(requester_id=u_inviter.id, addressee_id=u_invitee.id, status="accepted"),
    ])
    club = ClubDB(name="CLB Thử Thách Mới", description="Test Club")
    db_session.add(club)
    db_session.commit()

    db_session.add(ClubMemberDB(club_id=club.id, user_id=u_inviter.id))
    db_session.commit()

    h_inviter = _auth_header(u_inviter.email)
    h_invitee = _auth_header(u_invitee.email)

    res_inv = client.post(f"/clubs/{club.id}/invite/{u_invitee.id}", headers=h_inviter)
    assert res_inv.status_code == 200
    inv_data = res_inv.json()
    assert inv_data["club_id"] == club.id
    invitation_id = inv_data["id"]

    res_my = client.get("/clubs/my", headers=h_invitee)
    assert res_my.status_code == 200
    my_data = res_my.json()
    assert len(my_data["pending_invitations"]) == 1
    assert my_data["pending_invitations"][0]["id"] == invitation_id

    res_accept = client.post(f"/clubs/invitations/{invitation_id}/accept", headers=h_invitee)
    assert res_accept.status_code == 200
    assert res_accept.json()["is_joined"] is True

    res_my2 = client.get("/clubs/my", headers=h_invitee)
    assert res_my2.status_code == 200
    assert len(res_my2.json()["joined_clubs"]) == 1
    assert len(res_my2.json()["pending_invitations"]) == 0


def test_reject_club_invitation(client, db_session):
    u_inviter = UserDB(email="inviter2@club.test", password_hash=get_password_hash("Pass123"))
    u_invitee = UserDB(email="invitee2@club.test", password_hash=get_password_hash("Pass123"))
    db_session.add_all([u_inviter, u_invitee])
    db_session.commit()

    db_session.add_all([
        UserProfileDB(user_id=u_inviter.id, full_name="Người Mời 2"),
        UserProfileDB(user_id=u_invitee.id, full_name="Người Nhận 2"),
        FriendshipDB(requester_id=u_inviter.id, addressee_id=u_invitee.id, status="accepted"),
    ])
    club = ClubDB(name="CLB Từ Chối Test", description="Test Club 2")
    db_session.add(club)
    db_session.commit()

    db_session.add(ClubMemberDB(club_id=club.id, user_id=u_inviter.id))
    db_session.commit()

    h_inviter = _auth_header(u_inviter.email)
    h_invitee = _auth_header(u_invitee.email)

    res_inv = client.post(f"/clubs/{club.id}/invite/{u_invitee.id}", headers=h_inviter)
    assert res_inv.status_code == 200
    invitation_id = res_inv.json()["id"]

    res_del = client.delete(f"/clubs/invitations/{invitation_id}", headers=h_invitee)
    assert res_del.status_code == 200

    res_my = client.get("/clubs/my", headers=h_invitee)
    assert len(res_my.json()["pending_invitations"]) == 0


def test_create_and_disband_club(client, db_session):
    u_owner = UserDB(email="owner@club.test", password_hash=get_password_hash("Pass123"))
    u_member = UserDB(email="member@club.test", password_hash=get_password_hash("Pass123"))
    db_session.add_all([u_owner, u_member])
    db_session.commit()

    h_owner = _auth_header(u_owner.email)
    h_member = _auth_header(u_member.email)

    # 1. Owner tạo CLB mới
    res_create = client.post("/clubs", json={
        "name": "CLB Sài Gòn Night Run",
        "description": "Chạy đêm Sài Gòn",
        "location": "Quận 1, TP.HCM"
    }, headers=h_owner)
    assert res_create.status_code == 200
    created_club = res_create.json()
    club_id = created_club["club_id"]
    assert created_club["name"] == "CLB Sài Gòn Night Run"
    assert created_club["is_owner"] is True

    # 2. Thêm member vào CLB
    db_session.add(ClubMemberDB(club_id=club_id, user_id=u_member.id, role="member"))
    db_session.commit()

    # Member thường thử giải tán CLB -> 403 Forbidden
    res_disband_fail = client.delete(f"/clubs/{club_id}", headers=h_member)
    assert res_disband_fail.status_code == 403

    # Member thường rời CLB thành công
    res_leave = client.post(f"/clubs/{club_id}/leave", headers=h_member)
    assert res_leave.status_code == 200

    # Owner giải tán CLB thành công
    res_disband_ok = client.delete(f"/clubs/{club_id}", headers=h_owner)
    assert res_disband_ok.status_code == 200

    # Kiểm tra CLB đã bị xóa hoàn toàn khỏi DB
    res_detail = client.get(f"/clubs/{club_id}/detail", headers=h_owner)
    assert res_detail.status_code == 404


def test_create_club_event_and_permission_check(client, db_session):
    u_owner = UserDB(email="ev_owner@club.test", password_hash=get_password_hash("Pass123"))
    u_member = UserDB(email="ev_member@club.test", password_hash=get_password_hash("Pass123"))
    club = ClubDB(name="CLB Event Test", description="Sự kiện CLB")
    db_session.add_all([u_owner, u_member, club])
    db_session.commit()

    club.owner_id = u_owner.id
    db_session.add_all([
        ClubMemberDB(club_id=club.id, user_id=u_owner.id, role="admin"),
        ClubMemberDB(club_id=club.id, user_id=u_member.id, role="member"),
    ])
    db_session.commit()

    h_owner = _auth_header(u_owner.email)
    h_member = _auth_header(u_member.email)

    res_fail = client.post(f"/clubs/{club.id}/events", json={
        "title": "Chạy Hồ Tây",
        "event_time": "Chủ Nhật 05:00 AM",
        "location": "Công viên Bách Thảo",
        "description": "5 KM Pace 6:00"
    }, headers=h_member)
    assert res_fail.status_code == 403

    res_ok = client.post(f"/clubs/{club.id}/events", json={
        "title": "Chạy dài Hồ Cầu Giấy",
        "event_time": "Thứ Bảy 05:30 AM",
        "location": "Công viên Cầu Giấy",
        "description": "10 KM"
    }, headers=h_owner)
    assert res_ok.status_code == 200
    ev_data = res_ok.json()
    assert ev_data["title"] == "Chạy dài Hồ Cầu Giấy"
    assert ev_data["registered_count"] == 1
    assert ev_data["is_registered"] is True

    res_detail = client.get(f"/clubs/{club.id}/detail", headers=h_owner)
    assert res_detail.status_code == 200
    detail = res_detail.json()
    assert detail["latest_event"] is not None
    assert detail["latest_event"]["title"] == "Chạy dài Hồ Cầu Giấy"


def test_auto_cleanup_pending_invitation_if_already_joined(client, db_session):
    u_owner = UserDB(email="inv_owner@club.test", password_hash=get_password_hash("Pass123"))
    u_invitee = UserDB(email="inv_invitee@club.test", password_hash=get_password_hash("Pass123"))
    club = ClubDB(name="CLB Cleanup Inv Test", description="Test Club")
    db_session.add_all([u_owner, u_invitee, club])
    db_session.commit()

    db_session.add_all([
        ClubMemberDB(club_id=club.id, user_id=u_owner.id, role="admin"),
        FriendshipDB(requester_id=u_owner.id, addressee_id=u_invitee.id, status="accepted"),
    ])
    db_session.commit()

    h_owner = _auth_header(u_owner.email)
    h_invitee = _auth_header(u_invitee.email)

    res_inv = client.post(f"/clubs/{club.id}/invite/{u_invitee.id}", headers=h_owner)
    assert res_inv.status_code == 200

    res_join = client.post(f"/clubs/{club.id}/toggle-join", headers=h_invitee)
    assert res_join.status_code == 200
    assert res_join.json()["is_joined"] is True

    res_my = client.get("/clubs/my", headers=h_invitee)
    assert res_my.status_code == 200
    data = res_my.json()
    assert len(data["pending_invitations"]) == 0
    assert len(data["joined_clubs"]) == 1
    assert data["joined_clubs"][0]["club_id"] == club.id
