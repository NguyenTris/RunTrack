from datetime import date, datetime, timedelta, timezone
import math
from typing import Optional

from fastapi import HTTPException
from sqlalchemy import func, or_
from sqlalchemy.orm import Session

from admin_schemas import (
    AdminActivitiesPageResponse,
    AdminActivityItem,
    AdminClubItem,
    AdminClubMemberItem,
    AdminClubsPageResponse,
    AdminUserItem,
    AdminUsersPageResponse,
)
from models import (
    ActivityDB,
    ChatMessageDB,
    ClubDB,
    ClubEventDB,
    ClubEventRegistrationDB,
    ClubInvitationDB,
    ClubMemberDB,
    FriendshipDB,
    PasswordResetTokenDB,
    UserDB,
    UserProfileDB,
)
from services import VN_TZ, ensure_utc


def compute_total_pages(total: int, limit: int) -> int:
    return max(1, math.ceil(total / limit)) if total > 0 else 1


def parse_vn_date_bounds(
    from_date: Optional[str], to_date: Optional[str]
) -> tuple[Optional[datetime], Optional[datetime]]:
    start_utc: Optional[datetime] = None
    end_utc: Optional[datetime] = None
    try:
        if from_date:
            d_from = date.fromisoformat(from_date.strip())
            start_vn = datetime(d_from.year, d_from.month, d_from.day, tzinfo=VN_TZ)
            start_utc = start_vn.astimezone(timezone.utc)
        if to_date:
            d_to = date.fromisoformat(to_date.strip())
            end_vn = datetime(d_to.year, d_to.month, d_to.day, tzinfo=VN_TZ) + timedelta(days=1)
            end_utc = end_vn.astimezone(timezone.utc)
    except ValueError as exc:
        raise HTTPException(
            status_code=422, detail="Định dạng ngày không hợp lệ (cần YYYY-MM-DD)"
        ) from exc
    if start_utc and end_utc and start_utc >= end_utc:
        raise HTTPException(status_code=422, detail="Ngày bắt đầu phải nhỏ hơn hoặc bằng ngày kết thúc")
    return start_utc, end_utc


def to_admin_user_item(
    user: UserDB,
    profile: Optional[UserProfileDB],
    activities_count: int,
    total_distance_km: float,
) -> AdminUserItem:
    return AdminUserItem(
        id=user.id,
        email=user.email,
        full_name=(profile.full_name if profile and profile.full_name else user.email.split("@")[0]),
        role=user.role or "user",
        height_cm=float(profile.height_cm) if profile and profile.height_cm is not None else None,
        weight_kg=float(profile.weight_kg) if profile and profile.weight_kg is not None else None,
        weekly_goal_km=float(profile.weekly_goal_km) if profile and profile.weekly_goal_km is not None else 40.0,
        activities_count=int(activities_count or 0),
        total_distance_km=round(float(total_distance_km or 0.0), 2),
        created_at=user.created_at.isoformat() if user.created_at else None,
    )


def get_single_admin_user_item(user: UserDB, profile: Optional[UserProfileDB], db: Session) -> AdminUserItem:
    agg = (
        db.query(func.count(ActivityDB.id), func.coalesce(func.sum(ActivityDB.distance_km), 0.0))
        .filter(ActivityDB.user_id == user.id)
        .first()
    )
    return to_admin_user_item(user, profile, int(agg[0] or 0), float(agg[1] or 0.0))


def to_admin_activity_item(
    act: ActivityDB, user: UserDB, profile: Optional[UserProfileDB]
) -> AdminActivityItem:
    start_dt = ensure_utc(act.start_time).astimezone(VN_TZ) if act.start_time else datetime.now(VN_TZ)
    return AdminActivityItem(
        id=str(act.id),
        user_id=act.user_id,
        user_email=user.email,
        user_full_name=(profile.full_name if profile and profile.full_name else user.email.split("@")[0]),
        title=act.title or "Buổi chạy bộ",
        activity_type=act.activity_type or "Ngoài trời",
        distance_km=round(float(act.distance_km), 2),
        duration_seconds=int(act.duration_seconds),
        avg_pace_seconds=int(act.avg_pace_seconds or 0),
        calories_burned=int(act.calories_burned or 0),
        avg_heart_rate=int(act.avg_heart_rate) if act.avg_heart_rate is not None else None,
        start_time=start_dt.isoformat(),
    )


def to_admin_club_item(club: ClubDB, member_count: int) -> AdminClubItem:
    return AdminClubItem(
        club_id=club.id,
        name=club.name,
        description=club.description or "",
        member_count=int(member_count or 0),
        is_joined=False,
        created_at=club.created_at.isoformat() if club.created_at else None,
    )


def query_admin_users(
    db: Session,
    q: str,
    role: str,
    sort_by: str,
    order: str,
    page: int,
    limit: int,
) -> AdminUsersPageResponse:
    act_subq = (
        db.query(
            ActivityDB.user_id.label("uid"),
            func.count(ActivityDB.id).label("act_cnt"),
            func.coalesce(func.sum(ActivityDB.distance_km), 0.0).label("total_km"),
        )
        .group_by(ActivityDB.user_id)
        .subquery()
    )
    act_cnt_col = func.coalesce(act_subq.c.act_cnt, 0)
    total_km_col = func.coalesce(act_subq.c.total_km, 0.0)
    query = (
        db.query(UserDB, UserProfileDB, act_cnt_col, total_km_col)
        .outerjoin(UserProfileDB, UserDB.id == UserProfileDB.user_id)
        .outerjoin(act_subq, UserDB.id == act_subq.c.uid)
    )
    keyword = q.strip()
    if keyword:
        pattern = f"%{keyword}%"
        query = query.filter(or_(UserDB.email.ilike(pattern), UserProfileDB.full_name.ilike(pattern)))
    if role in ("user", "admin"):
        query = query.filter(UserDB.role == role)
    sort_map = {
        "id": UserDB.id,
        "full_name": func.coalesce(UserProfileDB.full_name, UserDB.email),
        "created_at": UserDB.created_at,
        "activities_count": act_cnt_col,
        "total_distance_km": total_km_col,
    }
    sort_col = sort_map.get(sort_by, UserDB.id)
    ordered = sort_col.desc() if order == "desc" else sort_col.asc()
    total = query.count()
    rows = query.order_by(ordered, UserDB.id.asc()).offset((page - 1) * limit).limit(limit).all()
    items = [to_admin_user_item(u, p, cnt, km) for u, p, cnt, km in rows]
    return AdminUsersPageResponse(
        items=items, total=total, page=page, limit=limit, total_pages=compute_total_pages(total, limit)
    )


def query_admin_activities(
    db: Session,
    q: str,
    user_id: Optional[int],
    from_date: Optional[str],
    to_date: Optional[str],
    min_distance_km: Optional[float],
    max_distance_km: Optional[float],
    sort_by: str,
    order: str,
    page: int,
    limit: int,
) -> AdminActivitiesPageResponse:
    query = (
        db.query(ActivityDB, UserDB, UserProfileDB)
        .join(UserDB, ActivityDB.user_id == UserDB.id)
        .outerjoin(UserProfileDB, UserDB.id == UserProfileDB.user_id)
    )
    keyword = q.strip()
    if keyword:
        pattern = f"%{keyword}%"
        query = query.filter(
            or_(
                ActivityDB.title.ilike(pattern),
                UserDB.email.ilike(pattern),
                UserProfileDB.full_name.ilike(pattern),
            )
        )
    if user_id is not None:
        query = query.filter(ActivityDB.user_id == user_id)
    start_utc, end_utc = parse_vn_date_bounds(from_date, to_date)
    if start_utc is not None:
        query = query.filter(ActivityDB.start_time >= start_utc)
    if end_utc is not None:
        query = query.filter(ActivityDB.start_time < end_utc)
    if min_distance_km is not None:
        query = query.filter(ActivityDB.distance_km >= min_distance_km)
    if max_distance_km is not None:
        query = query.filter(ActivityDB.distance_km <= max_distance_km)
    sort_map = {
        "start_time": ActivityDB.start_time,
        "distance_km": ActivityDB.distance_km,
        "duration_seconds": ActivityDB.duration_seconds,
        "avg_pace_seconds": ActivityDB.avg_pace_seconds,
        "calories_burned": ActivityDB.calories_burned,
    }
    sort_col = sort_map.get(sort_by, ActivityDB.start_time)
    ordered = sort_col.asc() if order == "asc" else sort_col.desc()
    total = query.count()
    rows = query.order_by(ordered, ActivityDB.id.desc()).offset((page - 1) * limit).limit(limit).all()
    items = [to_admin_activity_item(act, u, p) for act, u, p in rows]
    return AdminActivitiesPageResponse(
        items=items, total=total, page=page, limit=limit, total_pages=compute_total_pages(total, limit)
    )


def query_admin_clubs(
    db: Session, q: str, sort_by: str, order: str, page: int, limit: int
) -> AdminClubsPageResponse:
    mem_subq = (
        db.query(ClubMemberDB.club_id.label("cid"), func.count(ClubMemberDB.id).label("mem_cnt"))
        .group_by(ClubMemberDB.club_id)
        .subquery()
    )
    mem_cnt_col = func.coalesce(mem_subq.c.mem_cnt, 0)
    query = db.query(ClubDB, mem_cnt_col).outerjoin(mem_subq, ClubDB.id == mem_subq.c.cid)
    keyword = q.strip()
    if keyword:
        pattern = f"%{keyword}%"
        query = query.filter(or_(ClubDB.name.ilike(pattern), ClubDB.description.ilike(pattern)))
    sort_map = {
        "id": ClubDB.id,
        "name": ClubDB.name,
        "member_count": mem_cnt_col,
        "created_at": ClubDB.created_at,
    }
    sort_col = sort_map.get(sort_by, ClubDB.id)
    ordered = sort_col.desc() if order == "desc" else sort_col.asc()
    total = query.count()
    rows = query.order_by(ordered, ClubDB.id.asc()).offset((page - 1) * limit).limit(limit).all()
    items = [to_admin_club_item(club, cnt) for club, cnt in rows]
    return AdminClubsPageResponse(
        items=items, total=total, page=page, limit=limit, total_pages=compute_total_pages(total, limit)
    )


def delete_user_cascade(db: Session, user_id: int) -> None:
    db.query(ClubDB).filter(ClubDB.owner_id == user_id).update({ClubDB.owner_id: None})
    db.query(ClubMemberDB).filter(ClubMemberDB.user_id == user_id).delete()
    db.query(ClubEventRegistrationDB).filter(ClubEventRegistrationDB.user_id == user_id).delete()
    db.query(ClubInvitationDB).filter(
        or_(ClubInvitationDB.inviter_id == user_id, ClubInvitationDB.invitee_id == user_id)
    ).delete(synchronize_session=False)
    db.query(FriendshipDB).filter(
        or_(FriendshipDB.requester_id == user_id, FriendshipDB.addressee_id == user_id)
    ).delete(synchronize_session=False)
    db.query(ChatMessageDB).filter(
        or_(ChatMessageDB.sender_id == user_id, ChatMessageDB.receiver_id == user_id)
    ).delete(synchronize_session=False)
    db.query(PasswordResetTokenDB).filter(PasswordResetTokenDB.user_id == user_id).delete()
    db.query(ActivityDB).filter(ActivityDB.user_id == user_id).delete()
    db.query(UserProfileDB).filter(UserProfileDB.user_id == user_id).delete()
    db.query(UserDB).filter(UserDB.id == user_id).delete()


def delete_club_cascade(db: Session, club_id: int) -> None:
    event_ids = [row[0] for row in db.query(ClubEventDB.id).filter(ClubEventDB.club_id == club_id).all()]
    if event_ids:
        db.query(ClubEventRegistrationDB).filter(
            ClubEventRegistrationDB.event_id.in_(event_ids)
        ).delete(synchronize_session=False)
    db.query(ClubEventDB).filter(ClubEventDB.club_id == club_id).delete()
    db.query(ClubInvitationDB).filter(ClubInvitationDB.club_id == club_id).delete()
    db.query(ChatMessageDB).filter(ChatMessageDB.club_id == club_id).delete()
    db.query(ClubMemberDB).filter(ClubMemberDB.club_id == club_id).delete()
    db.query(ClubDB).filter(ClubDB.id == club_id).delete()


def list_club_members(db: Session, club_id: int) -> list[AdminClubMemberItem]:
    club = db.query(ClubDB).filter(ClubDB.id == club_id).first()
    if not club:
        raise HTTPException(status_code=404, detail="Không tìm thấy câu lạc bộ")
    rows = (
        db.query(ClubMemberDB, UserDB, UserProfileDB)
        .join(UserDB, ClubMemberDB.user_id == UserDB.id)
        .outerjoin(UserProfileDB, UserDB.id == UserProfileDB.user_id)
        .filter(ClubMemberDB.club_id == club_id)
        .order_by(ClubMemberDB.joined_at.desc(), ClubMemberDB.id.desc())
        .all()
    )
    return [
        AdminClubMemberItem(
            user_id=user.id,
            email=user.email,
            full_name=(profile.full_name if profile and profile.full_name else user.email.split("@")[0]),
            role=member.role or "member",
            joined_at=member.joined_at.isoformat() if member.joined_at else None,
        )
        for member, user, profile in rows
    ]


def add_club_member(db: Session, club_id: int, user_id: int, role: str) -> AdminClubMemberItem:
    if not db.query(ClubDB).filter(ClubDB.id == club_id).first():
        raise HTTPException(status_code=404, detail="Không tìm thấy câu lạc bộ")
    user = db.query(UserDB).filter(UserDB.id == user_id).first()
    if not user:
        raise HTTPException(status_code=404, detail="Không tìm thấy người dùng")
    existing = (
        db.query(ClubMemberDB)
        .filter(ClubMemberDB.club_id == club_id, ClubMemberDB.user_id == user_id)
        .first()
    )
    if existing:
        raise HTTPException(status_code=400, detail="Người dùng đã là thành viên của câu lạc bộ")
    member = ClubMemberDB(club_id=club_id, user_id=user_id, role=role)
    db.add(member)
    db.commit()
    db.refresh(member)
    profile = db.query(UserProfileDB).filter(UserProfileDB.user_id == user_id).first()
    return AdminClubMemberItem(
        user_id=user.id,
        email=user.email,
        full_name=(profile.full_name if profile and profile.full_name else user.email.split("@")[0]),
        role=member.role,
        joined_at=member.joined_at.isoformat() if member.joined_at else None,
    )


def remove_club_member(db: Session, club_id: int, user_id: int) -> None:
    member = (
        db.query(ClubMemberDB)
        .filter(ClubMemberDB.club_id == club_id, ClubMemberDB.user_id == user_id)
        .first()
    )
    if not member:
        raise HTTPException(status_code=404, detail="Không tìm thấy thành viên trong câu lạc bộ")
    db.delete(member)
    db.commit()
