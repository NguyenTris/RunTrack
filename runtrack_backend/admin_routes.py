from datetime import datetime, timedelta, timezone
from typing import List, Optional

from fastapi import APIRouter, Depends, HTTPException, Query, status
from sqlalchemy import func
from sqlalchemy.orm import Session

from admin_crud_service import (
    add_club_member,
    delete_club_cascade,
    delete_user_cascade,
    get_single_admin_user_item,
    list_club_members,
    query_admin_activities,
    query_admin_clubs,
    query_admin_users,
    remove_club_member,
    to_admin_activity_item,
    to_admin_club_item,
)
from admin_schemas import (
    AdminActivitiesPageResponse,
    AdminActivityCreate,
    AdminActivityItem,
    AdminActivityUpdate,
    AdminBulkDeleteIntRequest,
    AdminBulkDeleteResponse,
    AdminBulkDeleteStrRequest,
    AdminClubCreate,
    AdminClubItem,
    AdminClubMemberAdd,
    AdminClubMemberItem,
    AdminClubsPageResponse,
    AdminClubUpdate,
    AdminUserCreate,
    AdminUserItem,
    AdminUsersPageResponse,
    AdminUserUpdate,
)
from auth import get_password_hash, require_admin
from database import get_db
from models import ActivityDB, ClubDB, ClubMemberDB, UserDB, UserProfileDB
from schemas import AdminDailyStat, AdminStatsResponse, AdminTopRunner
from services import VN_TZ, ensure_utc

router = APIRouter(prefix="/admin", tags=["Admin"], dependencies=[Depends(require_admin)])


def _build_daily_stats(db: Session) -> List[AdminDailyStat]:
    today_vn = datetime.now(VN_TZ).replace(hour=0, minute=0, second=0, microsecond=0)
    start_vn = today_vn - timedelta(days=6)
    start_utc = start_vn.astimezone(timezone.utc)
    buckets = {
        (start_vn + timedelta(days=i)).date().isoformat(): {"count": 0, "distance": 0.0}
        for i in range(7)
    }
    activities = db.query(ActivityDB).filter(ActivityDB.start_time >= start_utc).all()
    for act in activities:
        if not act.start_time:
            continue
        day_key = ensure_utc(act.start_time).astimezone(VN_TZ).date().isoformat()
        if day_key in buckets:
            buckets[day_key]["count"] += 1
            buckets[day_key]["distance"] += float(act.distance_km)
    return [
        AdminDailyStat(date=day, activities_count=vals["count"], distance_km=round(vals["distance"], 2))
        for day, vals in buckets.items()
    ]


def _get_top_runners(db: Session, limit: int = 5) -> List[AdminTopRunner]:
    total_km_col = func.coalesce(func.sum(ActivityDB.distance_km), 0.0).label("total_km")
    rows = (
        db.query(UserDB, UserProfileDB, total_km_col, func.count(ActivityDB.id))
        .outerjoin(UserProfileDB, UserDB.id == UserProfileDB.user_id)
        .outerjoin(ActivityDB, UserDB.id == ActivityDB.user_id)
        .group_by(UserDB.id, UserProfileDB.id)
        .order_by(total_km_col.desc(), UserDB.id.asc())
        .limit(limit)
        .all()
    )
    return [
        AdminTopRunner(
            user_id=user.id,
            full_name=(profile.full_name if profile and profile.full_name else user.email.split("@")[0]),
            email=user.email,
            total_distance_km=round(float(total_km or 0.0), 2),
            activities_count=int(act_count or 0),
        )
        for user, profile, total_km, act_count in rows
    ]


@router.get("/stats", response_model=AdminStatsResponse)
async def get_admin_stats(db: Session = Depends(get_db)):
    totals = db.query(
        func.count(ActivityDB.id),
        func.coalesce(func.sum(ActivityDB.distance_km), 0.0),
        func.coalesce(func.sum(ActivityDB.calories_burned), 0),
    ).first()
    return AdminStatsResponse(
        total_users=db.query(UserDB).count(),
        total_activities=int(totals[0] or 0),
        total_distance_km=round(float(totals[1] or 0.0), 2),
        total_calories=int(totals[2] or 0),
        total_clubs=db.query(ClubDB).count(),
        daily_stats=_build_daily_stats(db),
        top_runners=_get_top_runners(db),
    )


@router.get("/users", response_model=AdminUsersPageResponse)
async def list_admin_users(
    q: str = "",
    role: str = "",
    sort_by: str = Query(default="id"),
    order: str = Query(default="asc", pattern="^(asc|desc)$"),
    page: int = Query(default=1, ge=1),
    limit: int = Query(default=20, ge=1, le=100),
    db: Session = Depends(get_db),
):
    return query_admin_users(db, q=q, role=role, sort_by=sort_by, order=order, page=page, limit=limit)


@router.post("/users", response_model=AdminUserItem, status_code=status.HTTP_201_CREATED)
async def create_admin_user(data: AdminUserCreate, db: Session = Depends(get_db)):
    if db.query(UserDB).filter(UserDB.email == data.email).first():
        raise HTTPException(status_code=400, detail="Email đã tồn tại trong hệ thống")
    user = UserDB(email=data.email, password_hash=get_password_hash(data.password), role=data.role)
    db.add(user)
    db.commit()
    db.refresh(user)
    profile = UserProfileDB(
        user_id=user.id,
        full_name=data.full_name.strip(),
        height_cm=data.height_cm,
        weight_kg=data.weight_kg,
        weekly_goal_km=data.weekly_goal_km,
    )
    db.add(profile)
    db.commit()
    db.refresh(profile)
    return get_single_admin_user_item(user, profile, db)


@router.put("/users/{user_id}", response_model=AdminUserItem)
async def update_admin_user(
    user_id: int,
    data: AdminUserUpdate,
    current_admin: UserDB = Depends(require_admin),
    db: Session = Depends(get_db),
):
    user = db.query(UserDB).filter(UserDB.id == user_id).first()
    if not user:
        raise HTTPException(status_code=404, detail="Không tìm thấy người dùng")
    if user_id == current_admin.id and data.role is not None and data.role != "admin":
        raise HTTPException(status_code=400, detail="Không thể tự hạ quyền tài khoản quản trị đang đăng nhập")
    profile = db.query(UserProfileDB).filter(UserProfileDB.user_id == user.id).first()
    if not profile:
        profile = UserProfileDB(user_id=user.id)
        db.add(profile)
    _apply_user_updates(user, profile, data)
    db.commit()
    db.refresh(user)
    db.refresh(profile)
    return get_single_admin_user_item(user, profile, db)


def _apply_user_updates(user: UserDB, profile: UserProfileDB, data: AdminUserUpdate) -> None:
    if data.role is not None:
        user.role = data.role
    if data.new_password:
        user.password_hash = get_password_hash(data.new_password)
    if data.full_name is not None:
        profile.full_name = data.full_name.strip()
    if data.height_cm is not None:
        profile.height_cm = data.height_cm
    if data.weight_kg is not None:
        profile.weight_kg = data.weight_kg
    if data.weekly_goal_km is not None:
        profile.weekly_goal_km = data.weekly_goal_km


@router.delete("/users/{user_id}")
async def delete_admin_user(
    user_id: int,
    current_admin: UserDB = Depends(require_admin),
    db: Session = Depends(get_db),
):
    if user_id == current_admin.id:
        raise HTTPException(status_code=400, detail="Không thể tự xóa tài khoản quản trị đang đăng nhập")
    if not db.query(UserDB).filter(UserDB.id == user_id).first():
        raise HTTPException(status_code=404, detail="Không tìm thấy người dùng")
    delete_user_cascade(db, user_id)
    db.commit()
    return {"message": "Đã xóa người dùng thành công"}


@router.post("/users/bulk-delete", response_model=AdminBulkDeleteResponse)
async def bulk_delete_admin_users(
    payload: AdminBulkDeleteIntRequest,
    current_admin: UserDB = Depends(require_admin),
    db: Session = Depends(get_db),
):
    deleted = 0
    skipped: list[int] = []
    for uid in dict.fromkeys(payload.ids):
        if uid == current_admin.id or not db.query(UserDB).filter(UserDB.id == uid).first():
            skipped.append(uid)
            continue
        delete_user_cascade(db, uid)
        deleted += 1
    db.commit()
    return AdminBulkDeleteResponse(
        deleted_count=deleted,
        skipped_ids=skipped,
        message=f"Đã xóa {deleted} người dùng",
    )


@router.get("/activities", response_model=AdminActivitiesPageResponse)
async def list_admin_activities(
    q: str = "",
    user_id: Optional[int] = Query(default=None, ge=1),
    from_date: Optional[str] = None,
    to_date: Optional[str] = None,
    min_distance_km: Optional[float] = Query(default=None, ge=0),
    max_distance_km: Optional[float] = Query(default=None, ge=0),
    sort_by: str = Query(default="start_time"),
    order: str = Query(default="desc", pattern="^(asc|desc)$"),
    page: int = Query(default=1, ge=1),
    limit: int = Query(default=20, ge=1, le=100),
    db: Session = Depends(get_db),
):
    return query_admin_activities(
        db,
        q=q,
        user_id=user_id,
        from_date=from_date,
        to_date=to_date,
        min_distance_km=min_distance_km,
        max_distance_km=max_distance_km,
        sort_by=sort_by,
        order=order,
        page=page,
        limit=limit,
    )


@router.post("/activities", response_model=AdminActivityItem, status_code=status.HTTP_201_CREATED)
async def create_admin_activity(data: AdminActivityCreate, db: Session = Depends(get_db)):
    user = db.query(UserDB).filter(UserDB.id == data.user_id).first()
    if not user:
        raise HTTPException(status_code=404, detail="Không tìm thấy người dùng")
    avg_pace = (
        data.avg_pace_seconds
        if data.avg_pace_seconds is not None
        else int(round(data.duration_seconds / data.distance_km))
    )
    calories = data.calories_burned if data.calories_burned is not None else int(round(data.distance_km * 65))
    start_time_utc = ensure_utc(data.start_time) if data.start_time else datetime.now(timezone.utc)
    activity = ActivityDB(
        user_id=user.id,
        title=data.title.strip(),
        activity_type=data.activity_type.strip(),
        distance_km=data.distance_km,
        duration_seconds=data.duration_seconds,
        avg_pace_seconds=avg_pace,
        calories_burned=calories,
        avg_heart_rate=data.avg_heart_rate,
        start_time=start_time_utc,
    )
    db.add(activity)
    db.commit()
    db.refresh(activity)
    profile = db.query(UserProfileDB).filter(UserProfileDB.user_id == user.id).first()
    return to_admin_activity_item(activity, user, profile)


def _apply_activity_updates(activity: ActivityDB, data: AdminActivityUpdate) -> None:
    if data.title is not None:
        activity.title = data.title.strip()
    if data.activity_type is not None:
        activity.activity_type = data.activity_type.strip()
    metrics_changed = data.distance_km is not None or data.duration_seconds is not None
    if data.distance_km is not None:
        activity.distance_km = data.distance_km
    if data.duration_seconds is not None:
        activity.duration_seconds = data.duration_seconds
    if data.avg_pace_seconds is not None:
        activity.avg_pace_seconds = data.avg_pace_seconds
    elif metrics_changed and activity.distance_km > 0:
        activity.avg_pace_seconds = int(round(activity.duration_seconds / activity.distance_km))
    if data.calories_burned is not None:
        activity.calories_burned = data.calories_burned
    if data.avg_heart_rate is not None:
        activity.avg_heart_rate = data.avg_heart_rate
    if data.start_time is not None:
        activity.start_time = ensure_utc(data.start_time)


@router.put("/activities/{activity_id}", response_model=AdminActivityItem)
async def update_admin_activity(activity_id: str, data: AdminActivityUpdate, db: Session = Depends(get_db)):
    activity = db.query(ActivityDB).filter(ActivityDB.id == activity_id).first()
    if not activity:
        raise HTTPException(status_code=404, detail="Không tìm thấy buổi chạy")
    _apply_activity_updates(activity, data)
    db.commit()
    db.refresh(activity)
    user = db.query(UserDB).filter(UserDB.id == activity.user_id).first()
    profile = db.query(UserProfileDB).filter(UserProfileDB.user_id == activity.user_id).first()
    return to_admin_activity_item(activity, user, profile)


@router.delete("/activities/{activity_id}")
async def delete_admin_activity(activity_id: str, db: Session = Depends(get_db)):
    activity = db.query(ActivityDB).filter(ActivityDB.id == activity_id).first()
    if not activity:
        raise HTTPException(status_code=404, detail="Không tìm thấy buổi chạy")
    db.delete(activity)
    db.commit()
    return {"message": "Đã xóa buổi chạy thành công"}


@router.post("/activities/bulk-delete", response_model=AdminBulkDeleteResponse)
async def bulk_delete_admin_activities(payload: AdminBulkDeleteStrRequest, db: Session = Depends(get_db)):
    deleted = 0
    skipped: list[str] = []
    for aid in dict.fromkeys(payload.ids):
        activity = db.query(ActivityDB).filter(ActivityDB.id == aid).first()
        if not activity:
            skipped.append(aid)
            continue
        db.delete(activity)
        deleted += 1
    db.commit()
    return AdminBulkDeleteResponse(
        deleted_count=deleted, skipped_ids=skipped, message=f"Đã xóa {deleted} buổi chạy"
    )


@router.get("/clubs", response_model=AdminClubsPageResponse)
async def list_admin_clubs(
    q: str = "",
    sort_by: str = Query(default="id"),
    order: str = Query(default="asc", pattern="^(asc|desc)$"),
    page: int = Query(default=1, ge=1),
    limit: int = Query(default=20, ge=1, le=100),
    db: Session = Depends(get_db),
):
    return query_admin_clubs(db, q=q, sort_by=sort_by, order=order, page=page, limit=limit)


@router.post("/clubs", response_model=AdminClubItem, status_code=status.HTTP_201_CREATED)
async def create_admin_club(data: AdminClubCreate, db: Session = Depends(get_db)):
    clean_name = data.name.strip()
    if not clean_name:
        raise HTTPException(status_code=422, detail="Tên câu lạc bộ không được để trống")
    if db.query(ClubDB).filter(ClubDB.name == clean_name).first():
        raise HTTPException(status_code=400, detail="Tên câu lạc bộ đã tồn tại")
    club = ClubDB(name=clean_name, description=data.description.strip())
    db.add(club)
    db.commit()
    db.refresh(club)
    return to_admin_club_item(club, 0)


@router.put("/clubs/{club_id}", response_model=AdminClubItem)
async def update_admin_club(club_id: int, data: AdminClubUpdate, db: Session = Depends(get_db)):
    club = db.query(ClubDB).filter(ClubDB.id == club_id).first()
    if not club:
        raise HTTPException(status_code=404, detail="Không tìm thấy câu lạc bộ")
    if data.name is not None:
        clean_name = data.name.strip()
        if not clean_name:
            raise HTTPException(status_code=422, detail="Tên câu lạc bộ không được để trống")
        if db.query(ClubDB).filter(ClubDB.name == clean_name, ClubDB.id != club_id).first():
            raise HTTPException(status_code=400, detail="Tên câu lạc bộ đã tồn tại")
        club.name = clean_name
    if data.description is not None:
        club.description = data.description.strip()
    db.commit()
    db.refresh(club)
    mem_cnt = db.query(ClubMemberDB).filter(ClubMemberDB.club_id == club_id).count()
    return to_admin_club_item(club, mem_cnt)


@router.delete("/clubs/{club_id}")
async def delete_admin_club(club_id: int, db: Session = Depends(get_db)):
    if not db.query(ClubDB).filter(ClubDB.id == club_id).first():
        raise HTTPException(status_code=404, detail="Không tìm thấy câu lạc bộ")
    delete_club_cascade(db, club_id)
    db.commit()
    return {"message": "Đã xóa câu lạc bộ thành công"}


@router.post("/clubs/bulk-delete", response_model=AdminBulkDeleteResponse)
async def bulk_delete_admin_clubs(payload: AdminBulkDeleteIntRequest, db: Session = Depends(get_db)):
    deleted = 0
    skipped: list[int] = []
    for cid in dict.fromkeys(payload.ids):
        if not db.query(ClubDB).filter(ClubDB.id == cid).first():
            skipped.append(cid)
            continue
        delete_club_cascade(db, cid)
        deleted += 1
    db.commit()
    return AdminBulkDeleteResponse(
        deleted_count=deleted, skipped_ids=skipped, message=f"Đã xóa {deleted} câu lạc bộ"
    )


@router.get("/clubs/{club_id}/members", response_model=List[AdminClubMemberItem])
async def get_admin_club_members(club_id: int, db: Session = Depends(get_db)):
    return list_club_members(db, club_id)


@router.post("/clubs/{club_id}/members", response_model=AdminClubMemberItem, status_code=status.HTTP_201_CREATED)
async def post_admin_club_member(club_id: int, payload: AdminClubMemberAdd, db: Session = Depends(get_db)):
    return add_club_member(db, club_id, payload.user_id, payload.role)


@router.delete("/clubs/{club_id}/members/{user_id}")
async def delete_admin_club_member(club_id: int, user_id: int, db: Session = Depends(get_db)):
    remove_club_member(db, club_id, user_id)
    return {"message": "Đã xóa thành viên khỏi câu lạc bộ"}
