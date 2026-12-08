from datetime import datetime, timezone

from auth import get_password_hash
from models import ActivityDB, ChatMessageDB, ClubEventDB, ClubMemberDB, FriendshipDB, UserDB, UserProfileDB


def _login_headers(client, email: str, password: str) -> dict[str, str]:
    resp = client.post("/auth/login", json={"email": email, "password": password})
    assert resp.status_code == 200
    return {"Authorization": f"Bearer {resp.json()['access_token']}"}


def _create_account(db_session, email: str, password: str, role: str, full_name: str) -> UserDB:
    user = UserDB(email=email, password_hash=get_password_hash(password), role=role)
    db_session.add(user)
    db_session.commit()
    db_session.refresh(user)
    db_session.add(UserProfileDB(user_id=user.id, full_name=full_name, weekly_goal_km=40.0))
    db_session.commit()
    return user


def test_admin_users_filter_sort_pagination_and_guards(client, db_session):
    admin = _create_account(db_session, "admin1@t.app", "Admin@123", "admin", "Alpha Admin")
    u1 = _create_account(db_session, "u1@t.app", "User@123", "user", "Beta Runner")
    u2 = _create_account(db_session, "u2@t.app", "User@123", "user", "Gamma Runner")
    db_session.add(ActivityDB(user_id=u2.id, title="Long", distance_km=15.0, duration_seconds=4500))
    db_session.add(ActivityDB(user_id=u1.id, title="Short", distance_km=3.0, duration_seconds=900))
    db_session.commit()
    headers = _login_headers(client, "admin1@t.app", "Admin@123")

    res = client.get("/admin/users?role=user&sort_by=total_distance_km&order=desc&page=1&limit=1", headers=headers)
    assert res.status_code == 200
    data = res.json()
    assert data["total"] == 2
    assert data["total_pages"] == 2
    assert data["items"][0]["id"] == u2.id

    demote = client.put(f"/admin/users/{admin.id}", headers=headers, json={"role": "user"})
    assert demote.status_code == 400

    upd = client.put(
        f"/admin/users/{u1.id}",
        headers=headers,
        json={"height_cm": 172.5, "weight_kg": 64.0, "new_password": "NewPass@456"},
    )
    assert upd.status_code == 200
    assert upd.json()["height_cm"] == 172.5
    assert upd.json()["weight_kg"] == 64.0
    assert client.post("/auth/login", json={"email": "u1@t.app", "password": "NewPass@456"}).status_code == 200


def test_admin_users_bulk_delete_and_cascade(client, db_session):
    admin = _create_account(db_session, "admin2@t.app", "Admin@123", "admin", "Root")
    u1 = _create_account(db_session, "d1@t.app", "Pass@123", "user", "Del One")
    u2 = _create_account(db_session, "d2@t.app", "Pass@123", "user", "Del Two")
    db_session.add(FriendshipDB(requester_id=u1.id, addressee_id=u2.id, status="accepted"))
    db_session.add(ChatMessageDB(conversation_id="dm_1_2", sender_id=u1.id, receiver_id=u2.id, content="hi"))
    db_session.commit()
    headers = _login_headers(client, "admin2@t.app", "Admin@123")

    bulk = client.post("/admin/users/bulk-delete", headers=headers, json={"ids": [admin.id, u1.id, 9999]})
    assert bulk.status_code == 200
    assert bulk.json()["deleted_count"] == 1
    assert admin.id in bulk.json()["skipped_ids"]
    assert 9999 in bulk.json()["skipped_ids"]
    assert db_session.query(FriendshipDB).count() == 0
    assert db_session.query(ChatMessageDB).count() == 0


def test_admin_activities_filter_sort_pace_recalc_and_bulk_delete(client, db_session):
    _create_account(db_session, "admin3@t.app", "Admin@123", "admin", "Root")
    runner = _create_account(db_session, "r3@t.app", "Pass@123", "user", "Runner Three")
    headers = _login_headers(client, "admin3@t.app", "Admin@123")

    d1 = datetime(2026, 5, 10, 6, 0, tzinfo=timezone.utc)
    d2 = datetime(2026, 5, 15, 6, 0, tzinfo=timezone.utc)
    a1 = client.post(
        "/admin/activities",
        headers=headers,
        json={
            "user_id": runner.id,
            "title": "Tempo Hồ Tây",
            "activity_type": "Ngoài trời",
            "distance_km": 10.0,
            "duration_seconds": 3000,
            "avg_heart_rate": 158,
            "start_time": d1.isoformat(),
        },
    ).json()
    a2 = client.post(
        "/admin/activities",
        headers=headers,
        json={
            "user_id": runner.id,
            "title": "Easy Treadmill",
            "activity_type": "Máy chạy",
            "distance_km": 4.0,
            "duration_seconds": 1600,
            "start_time": d2.isoformat(),
        },
    ).json()

    q_res = client.get(
        "/admin/activities?q=Hồ Tây&from_date=2026-05-09&to_date=2026-05-12&min_distance_km=5&max_distance_km=12",
        headers=headers,
    )
    assert q_res.status_code == 200
    assert q_res.json()["total"] == 1
    assert q_res.json()["items"][0]["id"] == a1["id"]

    upd = client.put(
        f"/admin/activities/{a1['id']}",
        headers=headers,
        json={"distance_km": 5.0, "duration_seconds": 1500},
    )
    assert upd.status_code == 200
    assert upd.json()["avg_pace_seconds"] == 300

    bulk = client.post("/admin/activities/bulk-delete", headers=headers, json={"ids": [a1["id"], a2["id"]]})
    assert bulk.status_code == 200
    assert bulk.json()["deleted_count"] == 2


def test_admin_clubs_sort_members_crud_and_bulk_delete(client, db_session):
    _create_account(db_session, "admin4@t.app", "Admin@123", "admin", "Root")
    u1 = _create_account(db_session, "c1@t.app", "Pass@123", "user", "Club One")
    u2 = _create_account(db_session, "c2@t.app", "Pass@123", "user", "Club Two")
    headers = _login_headers(client, "admin4@t.app", "Admin@123")

    c1 = client.post("/admin/clubs", headers=headers, json={"name": "CLB A", "description": "Trail núi"}).json()
    c2 = client.post("/admin/clubs", headers=headers, json={"name": "CLB B", "description": "Road city"}).json()

    add1 = client.post(f"/admin/clubs/{c2['club_id']}/members", headers=headers, json={"user_id": u1.id, "role": "admin"})
    add2 = client.post(f"/admin/clubs/{c2['club_id']}/members", headers=headers, json={"user_id": u2.id, "role": "member"})
    assert add1.status_code == 201
    assert add2.status_code == 201
    assert client.post(f"/admin/clubs/{c2['club_id']}/members", headers=headers, json={"user_id": u1.id}).status_code == 400

    members = client.get(f"/admin/clubs/{c2['club_id']}/members", headers=headers)
    assert members.status_code == 200
    assert len(members.json()) == 2

    sorted_clubs = client.get("/admin/clubs?sort_by=member_count&order=desc", headers=headers)
    assert sorted_clubs.status_code == 200
    assert sorted_clubs.json()["items"][0]["club_id"] == c2["club_id"]

    by_desc = client.get("/admin/clubs?q=Trail", headers=headers)
    assert by_desc.json()["total"] == 1
    assert by_desc.json()["items"][0]["club_id"] == c1["club_id"]

    assert client.delete(f"/admin/clubs/{c2['club_id']}/members/{u2.id}", headers=headers).status_code == 200
    assert db_session.query(ClubMemberDB).filter(ClubMemberDB.club_id == c2["club_id"]).count() == 1

    db_session.add(ClubEventDB(club_id=c2["club_id"], title="Weekend Run", schedule_text="CN", location="Công viên"))
    db_session.commit()
    bulk = client.post("/admin/clubs/bulk-delete", headers=headers, json={"ids": [c1["club_id"], c2["club_id"]]})
    assert bulk.status_code == 200
    assert bulk.json()["deleted_count"] == 2
    assert db_session.query(ClubEventDB).count() == 0


def test_admin_stats_period_accuracy_weighted_pace_and_growth(client, db_session):
    _create_account(db_session, "admin5@t.app", "Admin@123", "admin", "Root")
    r1 = _create_account(db_session, "s1@t.app", "Pass@123", "user", "Runner Stat 1")
    r2 = _create_account(db_session, "s2@t.app", "Pass@123", "user", "Runner Stat 2")
    _create_account(db_session, "idle@t.app", "Pass@123", "user", "Idle User")
    db_session.add_all(
        [
            ActivityDB(
                user_id=r1.id, title="Prev", distance_km=5.0, duration_seconds=1500,
                calories_burned=300, start_time=datetime(2026, 6, 2, 1, 0, tzinfo=timezone.utc),
            ),
            ActivityDB(
                user_id=r1.id, title="Curr 1", distance_km=10.0, duration_seconds=3000,
                calories_burned=600, start_time=datetime(2026, 6, 4, 1, 0, tzinfo=timezone.utc),
            ),
            ActivityDB(
                user_id=r2.id, title="Curr 2", distance_km=5.0, duration_seconds=2000,
                calories_burned=300, start_time=datetime(2026, 6, 6, 16, 30, tzinfo=timezone.utc),
            ),
        ]
    )
    db_session.commit()
    headers = _login_headers(client, "admin5@t.app", "Admin@123")

    resp = client.get("/admin/stats?from_date=2026-06-04&to_date=2026-06-06", headers=headers)
    assert resp.status_code == 200
    data = resp.json()
    assert data["total_activities"] == 3
    assert data["period_days"] == 3
    assert len(data["daily_stats"]) == 3
    assert data["period_metrics"]["active_users"] == 2
    assert data["period_metrics"]["total_distance_km"] == 15.0
    assert data["period_metrics"]["weighted_avg_pace_seconds"] == 333
    assert data["growth_pct"]["distance_pct"] == 200.0
    assert len(data["top_runners"]) == 2
    assert data["top_runners"][0]["user_id"] == r1.id
    assert data["top_runners"][0]["avg_pace_seconds"] == 300
