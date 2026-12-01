from datetime import datetime, timedelta, timezone

from models import ActivityDB, UserDB
from services import get_current_week_bounds


def _auth_headers(client, email="dash@runtrack.vn", full_name="Dash Runner"):
    client.post(
        "/auth/register",
        json={"email": email, "password": "Password123", "full_name": full_name},
    )
    token = client.post(
        "/auth/login",
        json={"email": email, "password": "Password123"},
    ).json()["access_token"]
    return {"Authorization": f"Bearer {token}"}


def _seed_week_and_old_activities(client, db_session, headers):
    client.put("/user/profile", headers=headers, json={"weekly_goal_km": 20.0})
    user = db_session.query(UserDB).filter_by(email="dash@runtrack.vn").first()
    week_start_vn, week_start_utc, _ = get_current_week_bounds()
    db_session.add(
        ActivityDB(
            user_id=user.id,
            title="Old Week Run",
            distance_km=15.0,
            duration_seconds=4500,
            start_time=week_start_utc - timedelta(days=2),
        )
    )
    db_session.commit()

    r1 = client.post(
        "/activities",
        headers=headers,
        json={
            "title": "Chạy sáng Thứ 2",
            "distance_km": 5.5,
            "duration_seconds": 1800,
            "start_time": (week_start_vn + timedelta(hours=6)).isoformat(),
        },
    )
    r2 = client.post(
        "/activities",
        headers=headers,
        json={
            "title": "Chạy chiều cùng ngày",
            "distance_km": 4.5,
            "duration_seconds": 1500,
            "start_time": (week_start_vn + timedelta(hours=17)).isoformat(),
        },
    )
    return r1, r2


def test_create_activity_and_home_stats(client, db_session):
    headers = _auth_headers(client)
    r1, r2 = _seed_week_and_old_activities(client, db_session, headers)
    assert r1.status_code == 201
    assert r1.json()["title"] == "Chạy sáng Thứ 2"
    assert r1.json()["duration_minutes"] == 30
    assert r2.status_code == 201

    stats = client.get("/dashboard/home-stats", headers=headers)
    assert stats.status_code == 200
    assert stats.json()["total_distance_km"] == 10.0
    assert stats.json()["weekly_goal_km"] == 20.0
    assert stats.json()["completion_percentage"] == 50


def test_recent_and_weekly_activities(client, db_session):
    headers = _auth_headers(client)
    _seed_week_and_old_activities(client, db_session, headers)

    recent = client.get("/dashboard/recent-activities?limit=2", headers=headers)
    assert recent.status_code == 200
    assert len(recent.json()) == 2
    assert isinstance(recent.json()[0]["id"], str)

    weekly = client.get("/activities/weekly", headers=headers)
    assert weekly.status_code == 200
    wdata = weekly.json()
    assert wdata["total_distance_km"] == 10.0
    assert len(wdata["days"]) == 7
    assert wdata["days"][0]["day"] == "monday"
    assert wdata["days"][0]["distance_km"] == 10.0
    assert wdata["days"][0]["completed"] is True
    assert wdata["days"][6]["completed"] is False


def test_create_activity_validation_error(client):
    headers = _auth_headers(client, email="val@runtrack.vn")
    bad = client.post(
        "/activities",
        headers=headers,
        json={"distance_km": -2.0, "duration_seconds": 0},
    )
    assert bad.status_code == 422


def test_get_user_activities_search_and_filter(client, db_session):
    headers = _auth_headers(client, email="history_search@runtrack.vn", full_name="Runner Search")

    # Tạo 3 buổi chạy với các loại và tiêu đề khác nhau
    a1 = client.post(
        "/activities",
        headers=headers,
        json={
            "title": "Chạy Hồ Gươm sáng sớm",
            "activity_type": "Ngoài trời",
            "distance_km": 5.2,
            "duration_seconds": 1800,
            "avg_heart_rate": 155,
        },
    )
    assert a1.status_code == 201
    assert a1.json()["activity_type"] == "Ngoài trời"
    assert a1.json()["avg_heart_rate"] == 155

    a2 = client.post(
        "/activities",
        headers=headers,
        json={
            "title": "Chạy máy Gym Fitness",
            "activity_type": "Máy chạy",
            "distance_km": 3.0,
            "duration_seconds": 1200,
            "avg_heart_rate": 140,
        },
    )
    assert a2.status_code == 201

    a3 = client.post(
        "/activities",
        headers=headers,
        json={
            "title": "Vẽ hình Trái Tim Hồ Tây",
            "activity_type": "GPS Art",
            "distance_km": 10.0,
            "duration_seconds": 3600,
            "avg_heart_rate": 160,
        },
    )
    assert a3.status_code == 201

    # 1. Lấy tất cả danh sách
    res_all = client.get("/activities", headers=headers)
    assert res_all.status_code == 200
    items = res_all.json()
    assert len(items) == 3

    # 2. Tìm kiếm theo từ khóa q="Hồ Gươm"
    res_q = client.get("/activities?q=Hồ Gươm", headers=headers)
    assert res_q.status_code == 200
    q_items = res_q.json()
    assert len(q_items) == 1
    assert q_items[0]["title"] == "Chạy Hồ Gươm sáng sớm"

    # 3. Lọc theo activity_type="Máy chạy"
    res_type = client.get("/activities?activity_type=Máy chạy", headers=headers)
    assert res_type.status_code == 200
    type_items = res_type.json()
    assert len(type_items) == 1
    assert type_items[0]["title"] == "Chạy máy Gym Fitness"

