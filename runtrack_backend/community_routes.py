import json
from datetime import datetime, timedelta, timezone
from typing import List, Literal, Optional

from fastapi import APIRouter, Depends, HTTPException, Query
from sqlalchemy import func, or_
from sqlalchemy.orm import Session

from auth import get_current_user
from database import get_db
from road_routing import generate_real_road_routes
from models import (
    ActivityDB,
    ChatMessageDB,
    ClubDB,
    ClubEventDB,
    ClubEventRegistrationDB,
    ClubInvitationDB,
    ClubMemberDB,
    FriendshipDB,
    GpsArtRouteDB,
    UserDB,
    UserProfileDB,
)
from schemas import (
    ClubDetailResponse,
    ClubEventItem,
    ClubInvitationItem,
    ClubMemberItem,
    ClubResponse,
    CreateClubEventRequest,
    CreateClubRequest,
    GpsArtRouteItem,
    MyClubsResponse,
    RoutePoint,
)
from services import (
    build_club_response,
    ensure_default_clubs,
    get_current_week_bounds,
    parse_route_points,
)

router = APIRouter(tags=["Community & GPS Art"])

DEFAULT_GPS_ART_ROUTES = (
    (
        "Trái Tim Hồ Gươm",
        5.2,
        "Hà Nội",
        "heart",
        [
            {"lat": 21.0285, "lng": 105.8522},
            {"lat": 21.0310, "lng": 105.8500},
            {"lat": 21.0322, "lng": 105.8520},
            {"lat": 21.0308, "lng": 105.8542},
            {"lat": 21.0322, "lng": 105.8564},
            {"lat": 21.0308, "lng": 105.8582},
            {"lat": 21.0276, "lng": 105.8562},
            {"lat": 21.0252, "lng": 105.8542},
            {"lat": 21.0276, "lng": 105.8522},
            {"lat": 21.0285, "lng": 105.8522},
        ],
    ),
    (
        "Khủng Long Hồ Tây",
        8.6,
        "Hà Nội",
        "dino",
        [
            {"lat": 21.0450, "lng": 105.8180},
            {"lat": 21.0485, "lng": 105.8205},
            {"lat": 21.0520, "lng": 105.8220},
            {"lat": 21.0510, "lng": 105.8260},
            {"lat": 21.0475, "lng": 105.8285},
            {"lat": 21.0440, "lng": 105.8265},
            {"lat": 21.0425, "lng": 105.8230},
            {"lat": 21.0450, "lng": 105.8180},
        ],
    ),
    (
        "Sét Đánh Thủ Thiêm",
        6.4,
        "TP.HCM",
        "bolt",
        [
            {"lat": 10.7785, "lng": 106.7090},
            {"lat": 10.7745, "lng": 106.7055},
            {"lat": 10.7740, "lng": 106.7100},
            {"lat": 10.7690, "lng": 106.7065},
            {"lat": 10.7725, "lng": 106.7130},
            {"lat": 10.7735, "lng": 106.7095},
            {"lat": 10.7785, "lng": 106.7090},
        ],
    ),
    (
        "Ngôi Sao Công Viên Gia Định",
        4.8,
        "TP.HCM",
        "star",
        [
            {"lat": 10.8135, "lng": 106.6765},
            {"lat": 10.8108, "lng": 106.6780},
            {"lat": 10.8105, "lng": 106.6812},
            {"lat": 10.8085, "lng": 106.6788},
            {"lat": 10.8058, "lng": 106.6798},
            {"lat": 10.8075, "lng": 106.6765},
            {"lat": 10.8058, "lng": 106.6732},
            {"lat": 10.8085, "lng": 106.6742},
            {"lat": 10.8105, "lng": 106.6718},
            {"lat": 10.8135, "lng": 106.6765},
        ],
    ),
)


def ensure_default_gps_art_routes(db: Session) -> list[GpsArtRouteDB]:
    """Khởi tạo 4 tuyến GPS Art mẫu nếu chưa tồn tại trong cơ sở dữ liệu."""
    created = False
    for name, distance_km, city, icon_key, points in DEFAULT_GPS_ART_ROUTES:
        if not db.query(GpsArtRouteDB).filter(GpsArtRouteDB.name == name).first():
            db.add(
                GpsArtRouteDB(
                    name=name,
                    distance_km=distance_km,
                    city=city,
                    icon_key=icon_key,
                    points_json=json.dumps(points),
                )
            )
            created = True
    if created:
        db.commit()
    return db.query(GpsArtRouteDB).order_by(GpsArtRouteDB.id.asc()).all()


def _build_club_event_item(event: ClubEventDB, user_id: int, db: Session) -> ClubEventItem:
    registered_count = (
        db.query(ClubEventRegistrationDB)
        .filter(ClubEventRegistrationDB.event_id == event.id)
        .count()
    )
    is_registered = (
        db.query(ClubEventRegistrationDB)
        .filter(
            ClubEventRegistrationDB.event_id == event.id,
            ClubEventRegistrationDB.user_id == user_id,
        )
        .first()
        is not None
    )
    return ClubEventItem(
        event_id=event.id,
        club_id=event.club_id,
        title=event.title,
        schedule_text=event.schedule_text or "",
        location=event.location or "",
        registered_count=registered_count,
        is_registered=is_registered,
    )


def _build_club_invitation_item(invitation: ClubInvitationDB, db: Session) -> ClubInvitationItem:
    club = db.query(ClubDB).filter(ClubDB.id == invitation.club_id).first()
    club_name = club.name if club else "Câu lạc bộ"
    member_count = db.query(ClubMemberDB).filter(ClubMemberDB.club_id == invitation.club_id).count()

    inviter = db.query(UserDB).filter(UserDB.id == invitation.inviter_id).first()
    inviter_profile = db.query(UserProfileDB).filter(UserProfileDB.user_id == invitation.inviter_id).first() if inviter else None

    inviter_name = (
        inviter_profile.full_name if inviter_profile and inviter_profile.full_name
        else (inviter.email.split("@")[0] if inviter else "Người dùng")
    )
    inviter_avatar_url = inviter_profile.avatar_url if inviter_profile and inviter_profile.avatar_url else (inviter.avatar_url if inviter else None)

    return ClubInvitationItem(
        id=invitation.id,
        club_id=invitation.club_id,
        club_name=club_name,
        inviter_id=invitation.inviter_id,
        inviter_name=inviter_name,
        inviter_avatar_url=inviter_avatar_url,
        club_member_count=member_count,
        created_at=invitation.created_at.isoformat() if invitation.created_at else None,
    )


@router.get("/clubs/my", response_model=MyClubsResponse)
async def get_my_clubs(
    current_user: UserDB = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    if db.query(ClubDB).count() == 0:
        ensure_default_clubs(db)

    memberships = db.query(ClubMemberDB).filter(ClubMemberDB.user_id == current_user.id).all()
    joined_club_ids = [m.club_id for m in memberships]

    joined_clubs: List[ClubResponse] = []
    if joined_club_ids:
        clubs = db.query(ClubDB).filter(ClubDB.id.in_(joined_club_ids)).all()

        def get_last_activity_time(c: ClubDB) -> datetime:
            last_msg = (
                db.query(ChatMessageDB.created_at)
                .filter(ChatMessageDB.club_id == c.id)
                .order_by(ChatMessageDB.id.desc())
                .first()
            )
            if last_msg and last_msg[0]:
                return last_msg[0]

            last_event = (
                db.query(ClubEventDB.created_at)
                .filter(ClubEventDB.club_id == c.id)
                .order_by(ClubEventDB.id.desc())
                .first()
            )
            if last_event and last_event[0]:
                return last_event[0]

            mem = (
                db.query(ClubMemberDB.joined_at)
                .filter(ClubMemberDB.club_id == c.id, ClubMemberDB.user_id == current_user.id)
                .first()
            )
            if mem and mem[0]:
                return mem[0]

            return datetime.min

        clubs.sort(key=get_last_activity_time, reverse=True)
        joined_clubs = [build_club_response(c, db, current_user.id) for c in clubs]

    invitations = (
        db.query(ClubInvitationDB)
        .filter(
            ClubInvitationDB.invitee_id == current_user.id,
            ClubInvitationDB.status == "pending",
        )
        .order_by(ClubInvitationDB.id.desc())
        .all()
    )

    valid_invitations = []
    invitation_changed = False
    for inv in invitations:
        if inv.club_id in joined_club_ids:
            inv.status = "accepted"
            invitation_changed = True
        else:
            valid_invitations.append(inv)

    if invitation_changed:
        db.commit()

    pending_invitations = [_build_club_invitation_item(inv, db) for inv in valid_invitations]

    return MyClubsResponse(
        joined_clubs=joined_clubs,
        pending_invitations=pending_invitations,
    )


@router.get("/search/clubs", response_model=List[ClubResponse])
async def search_clubs(
    q: str = "",
    page: int = Query(default=1, ge=1),
    limit: int = Query(default=10, ge=1, le=50),
    current_user: UserDB = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    if db.query(ClubDB).count() == 0:
        ensure_default_clubs(db)
    query = db.query(ClubDB)
    keyword = q.strip()
    if keyword:
        query = query.filter(ClubDB.name.ilike(f"%{keyword}%"))
    clubs = query.order_by(ClubDB.id.asc()).offset((page - 1) * limit).limit(limit).all()
    return [build_club_response(club, db, current_user.id) for club in clubs]


@router.post("/clubs/{club_id}/toggle-join", response_model=ClubResponse)
async def toggle_join_club(
    club_id: int,
    current_user: UserDB = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    club = db.query(ClubDB).filter(ClubDB.id == club_id).first()
    if not club:
        raise HTTPException(status_code=404, detail="Không tìm thấy câu lạc bộ")
    membership = (
        db.query(ClubMemberDB)
        .filter(ClubMemberDB.club_id == club_id, ClubMemberDB.user_id == current_user.id)
        .first()
    )
    if membership:
        db.delete(membership)
    else:
        db.add(ClubMemberDB(club_id=club_id, user_id=current_user.id))
    db.commit()
    return build_club_response(club, db, current_user.id)


@router.get("/clubs/{club_id}/detail", response_model=ClubDetailResponse)
async def get_club_detail(
    club_id: int,
    current_user: UserDB = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    club = db.query(ClubDB).filter(ClubDB.id == club_id).first()
    if not club:
        raise HTTPException(status_code=404, detail="Không tìm thấy câu lạc bộ")

    member_rows = (
        db.query(ClubMemberDB, UserDB, UserProfileDB)
        .join(UserDB, ClubMemberDB.user_id == UserDB.id)
        .outerjoin(UserProfileDB, UserDB.id == UserProfileDB.user_id)
        .filter(ClubMemberDB.club_id == club_id)
        .order_by(ClubMemberDB.joined_at.asc())
        .all()
    )

    member_count = len(member_rows)
    member_ids = [u.id for _, u, _ in member_rows]

    total_distance_km = 0.0
    active_members_week = 0
    weekly_km_map: dict[int, float] = {}
    total_km_map: dict[int, float] = {}

    if member_ids:
        total_dist_row = (
            db.query(func.coalesce(func.sum(ActivityDB.distance_km), 0.0))
            .filter(ActivityDB.user_id.in_(member_ids))
            .scalar()
        )
        total_distance_km = round(float(total_dist_row or 0.0), 2)

        now_utc = datetime.now(timezone.utc)
        seven_days_ago = now_utc - timedelta(days=7)
        active_count = (
            db.query(func.count(func.distinct(ActivityDB.user_id)))
            .filter(
                ActivityDB.user_id.in_(member_ids),
                ActivityDB.start_time >= seven_days_ago,
            )
            .scalar()
        )
        active_members_week = int(active_count or 0)

        _, week_start_utc, week_end_utc = get_current_week_bounds()
        agg_weekly = (
            db.query(ActivityDB.user_id, func.coalesce(func.sum(ActivityDB.distance_km), 0.0))
            .filter(
                ActivityDB.user_id.in_(member_ids),
                ActivityDB.start_time >= week_start_utc,
                ActivityDB.start_time < week_end_utc,
            )
            .group_by(ActivityDB.user_id)
            .all()
        )
        weekly_km_map = {uid: round(float(km or 0.0), 2) for uid, km in agg_weekly}

        agg_total = (
            db.query(ActivityDB.user_id, func.coalesce(func.sum(ActivityDB.distance_km), 0.0))
            .filter(ActivityDB.user_id.in_(member_ids))
            .group_by(ActivityDB.user_id)
            .all()
        )
        total_km_map = {uid: round(float(km or 0.0), 2) for uid, km in agg_total}

    def _determine_member_role_label(m_user_id: int, m_role: str) -> str:
        if club.owner_id is not None and m_user_id == club.owner_id:
            return "Trưởng nhóm"
        if m_role in ("admin", "owner", "Trưởng nhóm"):
            return "Trưởng nhóm"
        return "Thành viên"

    members = [
        ClubMemberItem(
            user_id=user.id,
            full_name=(profile.full_name if profile and profile.full_name else user.email.split("@")[0]),
            avatar_url=(profile.avatar_url if profile and profile.avatar_url else user.avatar_url),
            role=_determine_member_role_label(user.id, membership.role or "member"),
            total_km=total_km_map.get(user.id, 0.0),
            weekly_km=weekly_km_map.get(user.id, 0.0),
            joined_at=membership.joined_at.isoformat() if membership.joined_at else None,
        )
        for membership, user, profile in member_rows
    ]
    members.sort(key=lambda m: (-m.total_km, -m.weekly_km, m.user_id))

    events = db.query(ClubEventDB).filter(ClubEventDB.club_id == club_id).order_by(ClubEventDB.id.desc()).all()
    event_items = [_build_club_event_item(ev, current_user.id, db) for ev in events]
    latest_event = event_items[0] if event_items else None

    location = latest_event.location if latest_event and latest_event.location else "Hà Nội"
    created_at_str = club.created_at.strftime("%d/%m/%Y") if hasattr(club, "created_at") and club.created_at else "01/01/2026"

    user_membership = (
        db.query(ClubMemberDB)
        .filter(ClubMemberDB.club_id == club_id, ClubMemberDB.user_id == current_user.id)
        .first()
    )
    is_joined = user_membership is not None
    is_owner = (
        (club.owner_id is not None and club.owner_id == current_user.id)
        or (user_membership is not None and user_membership.role in ("admin", "owner", "Trưởng nhóm"))
    )
    current_user_role = user_membership.role if user_membership else None

    return ClubDetailResponse(
        club_id=club.id,
        name=club.name,
        description=club.description or "",
        location=location,
        created_at=created_at_str,
        member_count=member_count,
        total_distance_km=total_distance_km,
        active_members_week=active_members_week,
        is_joined=is_joined,
        is_owner=is_owner,
        current_user_role=current_user_role,
        latest_event=latest_event,
        members=members,
        events=event_items,
    )


@router.post("/clubs", response_model=ClubDetailResponse)
async def create_club(
    body: CreateClubRequest,
    current_user: UserDB = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    name_clean = body.name.strip()
    if not name_clean:
        raise HTTPException(status_code=400, detail="Tên câu lạc bộ không được để trống")

    existing = db.query(ClubDB).filter(ClubDB.name.ilike(name_clean)).first()
    if existing:
        raise HTTPException(status_code=400, detail="Tên câu lạc bộ đã tồn tại, vui lòng chọn tên khác")

    new_club = ClubDB(
        name=name_clean,
        description=(body.description or "").strip(),
        owner_id=current_user.id,
    )
    db.add(new_club)
    db.commit()
    db.refresh(new_club)

    membership = ClubMemberDB(club_id=new_club.id, user_id=current_user.id, role="admin")
    db.add(membership)

    loc_clean = (body.location or "").strip()
    if loc_clean:
        welcome_event = ClubEventDB(
            club_id=new_club.id,
            title=f"Buổi tập đầu tiên cùng {new_club.name}",
            schedule_text="Cuối tuần này 05:30 AM",
            location=loc_clean,
        )
        db.add(welcome_event)

    db.commit()
    return await get_club_detail(new_club.id, current_user, db)


@router.delete("/clubs/{club_id}")
async def disband_club(
    club_id: int,
    current_user: UserDB = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    club = db.query(ClubDB).filter(ClubDB.id == club_id).first()
    if not club:
        raise HTTPException(status_code=404, detail="Không tìm thấy câu lạc bộ")

    user_mem = (
        db.query(ClubMemberDB)
        .filter(ClubMemberDB.club_id == club_id, ClubMemberDB.user_id == current_user.id)
        .first()
    )
    is_owner = (club.owner_id == current_user.id) or (user_mem and user_mem.role in ("admin", "owner"))
    if not is_owner:
        raise HTTPException(status_code=403, detail="Chỉ trưởng nhóm mới có quyền giải tán câu lạc bộ")

    db.query(ClubInvitationDB).filter(ClubInvitationDB.club_id == club_id).delete(synchronize_session=False)
    db.query(ClubEventRegistrationDB).filter(
        ClubEventRegistrationDB.event_id.in_(
            db.query(ClubEventDB.id).filter(ClubEventDB.club_id == club_id)
        )
    ).delete(synchronize_session=False)
    db.query(ClubEventDB).filter(ClubEventDB.club_id == club_id).delete(synchronize_session=False)
    db.query(ChatMessageDB).filter(ChatMessageDB.club_id == club_id).delete(synchronize_session=False)
    db.query(ClubMemberDB).filter(ClubMemberDB.club_id == club_id).delete(synchronize_session=False)
    db.delete(club)

    db.commit()
    return {"message": "Đã giải tán câu lạc bộ thành công"}


@router.post("/clubs/{club_id}/leave")
async def leave_club(
    club_id: int,
    current_user: UserDB = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    club = db.query(ClubDB).filter(ClubDB.id == club_id).first()
    if not club:
        raise HTTPException(status_code=404, detail="Không tìm thấy câu lạc bộ")

    user_mem = (
        db.query(ClubMemberDB)
        .filter(ClubMemberDB.club_id == club_id, ClubMemberDB.user_id == current_user.id)
        .first()
    )
    if not user_mem:
        raise HTTPException(status_code=400, detail="Bạn không phải là thành viên của câu lạc bộ này")

    total_members = db.query(ClubMemberDB).filter(ClubMemberDB.club_id == club_id).count()
    is_owner = (club.owner_id == current_user.id) or (user_mem.role in ("admin", "owner"))

    if is_owner and total_members > 1:
        raise HTTPException(
            status_code=400,
            detail="Trưởng nhóm không thể rời câu lạc bộ khi còn thành viên khác. Vui lòng giải tán câu lạc bộ hoặc chuyển quyền trưởng nhóm",
        )

    db.delete(user_mem)
    if total_members <= 1:
        db.query(ClubInvitationDB).filter(ClubInvitationDB.club_id == club_id).delete(synchronize_session=False)
        db.query(ClubEventRegistrationDB).filter(
            ClubEventRegistrationDB.event_id.in_(
                db.query(ClubEventDB.id).filter(ClubEventDB.club_id == club_id)
            )
        ).delete(synchronize_session=False)
        db.query(ClubEventDB).filter(ClubEventDB.club_id == club_id).delete(synchronize_session=False)
        db.query(ChatMessageDB).filter(ChatMessageDB.club_id == club_id).delete(synchronize_session=False)
        db.delete(club)

    db.commit()
    return {"message": "Đã rời câu lạc bộ thành công"}


@router.post("/clubs/{club_id}/invite/{friend_id}", response_model=ClubInvitationItem)
async def invite_friend_to_club(
    club_id: int,
    friend_id: int,
    current_user: UserDB = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    club = db.query(ClubDB).filter(ClubDB.id == club_id).first()
    if not club:
        raise HTTPException(status_code=404, detail="Không tìm thấy câu lạc bộ")

    inviter_membership = (
        db.query(ClubMemberDB)
        .filter(ClubMemberDB.club_id == club_id, ClubMemberDB.user_id == current_user.id)
        .first()
    )
    if not inviter_membership:
        raise HTTPException(status_code=403, detail="Bạn phải là thành viên câu lạc bộ mới được gửi lời mời")

    friend_user = db.query(UserDB).filter(UserDB.id == friend_id).first()
    if not friend_user:
        raise HTTPException(status_code=404, detail="Không tìm thấy người dùng bạn bè")

    friendship = (
        db.query(FriendshipDB)
        .filter(
            or_(
                (FriendshipDB.requester_id == current_user.id) & (FriendshipDB.addressee_id == friend_id),
                (FriendshipDB.requester_id == friend_id) & (FriendshipDB.addressee_id == current_user.id),
            ),
            FriendshipDB.status == "accepted",
        )
        .first()
    )
    if not friendship:
        raise HTTPException(status_code=400, detail="Chỉ có thể mời người trong danh sách bạn bè")

    existing_member = (
        db.query(ClubMemberDB)
        .filter(ClubMemberDB.club_id == club_id, ClubMemberDB.user_id == friend_id)
        .first()
    )
    if existing_member:
        raise HTTPException(status_code=400, detail="Người dùng này đã là thành viên của câu lạc bộ")

    existing_invitation = (
        db.query(ClubInvitationDB)
        .filter(
            ClubInvitationDB.club_id == club_id,
            ClubInvitationDB.invitee_id == friend_id,
            ClubInvitationDB.status == "pending",
        )
        .first()
    )
    if existing_invitation:
        return _build_club_invitation_item(existing_invitation, db)

    invitation = ClubInvitationDB(
        club_id=club_id,
        inviter_id=current_user.id,
        invitee_id=friend_id,
        status="pending",
    )
    db.add(invitation)
    db.commit()
    db.refresh(invitation)
    return _build_club_invitation_item(invitation, db)


@router.post("/clubs/invitations/{invitation_id}/accept", response_model=ClubResponse)
async def accept_club_invitation(
    invitation_id: int,
    current_user: UserDB = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    invitation = (
        db.query(ClubInvitationDB)
        .filter(
            ClubInvitationDB.id == invitation_id,
            ClubInvitationDB.invitee_id == current_user.id,
            ClubInvitationDB.status == "pending",
        )
        .first()
    )
    if not invitation:
        raise HTTPException(status_code=404, detail="Lời mời không hợp lệ hoặc đã được xử lý")

    club = db.query(ClubDB).filter(ClubDB.id == invitation.club_id).first()
    if not club:
        raise HTTPException(status_code=404, detail="Không tìm thấy câu lạc bộ")

    invitation.status = "accepted"

    existing_membership = (
        db.query(ClubMemberDB)
        .filter(ClubMemberDB.club_id == invitation.club_id, ClubMemberDB.user_id == current_user.id)
        .first()
    )
    if not existing_membership:
        db.add(ClubMemberDB(club_id=invitation.club_id, user_id=current_user.id))

    db.commit()
    return build_club_response(club, db, current_user.id)


@router.delete("/clubs/invitations/{invitation_id}")
async def reject_or_cancel_club_invitation(
    invitation_id: int,
    current_user: UserDB = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    invitation = (
        db.query(ClubInvitationDB)
        .filter(
            ClubInvitationDB.id == invitation_id,
            or_(
                ClubInvitationDB.invitee_id == current_user.id,
                ClubInvitationDB.inviter_id == current_user.id,
            ),
        )
        .first()
    )
    if not invitation:
        raise HTTPException(status_code=404, detail="Không tìm thấy lời mời câu lạc bộ")

    db.delete(invitation)
    db.commit()
    return {"message": "Đã xóa lời mời câu lạc bộ thành công"}



@router.post("/clubs/{club_id}/events", response_model=ClubEventItem)
async def create_club_event(
    club_id: int,
    body: CreateClubEventRequest,
    current_user: UserDB = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    club = db.query(ClubDB).filter(ClubDB.id == club_id).first()
    if not club:
        raise HTTPException(status_code=404, detail="Không tìm thấy câu lạc bộ")

    user_mem = (
        db.query(ClubMemberDB)
        .filter(ClubMemberDB.club_id == club_id, ClubMemberDB.user_id == current_user.id)
        .first()
    )
    is_owner = (club.owner_id == current_user.id) or (user_mem and user_mem.role in ("admin", "owner"))
    if not is_owner:
        raise HTTPException(status_code=403, detail="Chỉ trưởng nhóm mới có quyền tạo sự kiện cho câu lạc bộ")

    title_clean = body.title.strip()
    if not title_clean:
        raise HTTPException(status_code=400, detail="Tên sự kiện không được để trống")

    time_clean = body.event_time.strip()
    loc_clean = body.location.strip()
    desc_clean = (body.description or "").strip()

    if desc_clean and desc_clean not in time_clean:
        time_clean = f"{time_clean} ({desc_clean})"

    event = ClubEventDB(
        club_id=club_id,
        title=title_clean,
        schedule_text=time_clean,
        location=loc_clean,
    )
    db.add(event)
    db.commit()
    db.refresh(event)

    registration = ClubEventRegistrationDB(event_id=event.id, user_id=current_user.id)
    db.add(registration)
    db.commit()

    return _build_club_event_item(event, current_user.id, db)


@router.post("/clubs/events/{event_id}/toggle-register", response_model=ClubEventItem)
async def toggle_register_club_event(
    event_id: int,
    current_user: UserDB = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    event = db.query(ClubEventDB).filter(ClubEventDB.id == event_id).first()
    if not event:
        raise HTTPException(status_code=404, detail="Không tìm thấy sự kiện câu lạc bộ")

    registration = (
        db.query(ClubEventRegistrationDB)
        .filter(
            ClubEventRegistrationDB.event_id == event_id,
            ClubEventRegistrationDB.user_id == current_user.id,
        )
        .first()
    )
    if registration:
        db.delete(registration)
    else:
        db.add(ClubEventRegistrationDB(event_id=event_id, user_id=current_user.id))
    db.commit()
    return _build_club_event_item(event, current_user.id, db)


@router.get("/gps-art/routes", response_model=List[GpsArtRouteItem])
async def get_gps_art_routes(
    lat: Optional[float] = Query(default=None, ge=-90.0, le=90.0),
    lon: Optional[float] = Query(default=None, ge=-180.0, le=180.0),
    city: Optional[str] = Query(default=None, max_length=80),
    route_mode: Literal["shortest", "low_traffic"] = Query(default="shortest"),
    target_distance_km: Optional[float] = Query(default=None, ge=0.3, le=50.0),
    db: Session = Depends(get_db),
):
    if lat is not None and lon is not None:
        return await generate_real_road_routes(
            lat,
            lon,
            city_label=city,
            route_mode=route_mode,
            target_distance_km=target_distance_km,
        )
    if db.query(GpsArtRouteDB).count() == 0:
        ensure_default_gps_art_routes(db)

    query = db.query(GpsArtRouteDB)
    if city and city.strip():
        city_clean = city.strip().lower()
        if any(alias in city_clean for alias in ["hồ chí minh", "ho chi minh", "hcm", "saigon", "sài gòn", "tp.hcm", "tphcm"]):
            routes = (
                query.filter(
                    or_(
                        GpsArtRouteDB.city.ilike("%TP.HCM%"),
                        GpsArtRouteDB.city.ilike("%Hồ Chí Minh%"),
                        GpsArtRouteDB.city.ilike("%HCM%"),
                    )
                )
                .order_by(GpsArtRouteDB.id.asc())
                .all()
            )
        elif any(alias in city_clean for alias in ["hà nội", "ha noi", "hanoi"]):
            routes = (
                query.filter(
                    or_(
                        GpsArtRouteDB.city.ilike("%Hà Nội%"),
                        GpsArtRouteDB.city.ilike("%Hanoi%"),
                    )
                )
                .order_by(GpsArtRouteDB.id.asc())
                .all()
            )
        else:
            routes = (
                query.filter(GpsArtRouteDB.city.ilike(f"%{city.strip()}%"))
                .order_by(GpsArtRouteDB.id.asc())
                .all()
            )

        if not routes:
            routes = query.order_by(GpsArtRouteDB.id.asc()).all()
    else:
        routes = query.order_by(GpsArtRouteDB.id.asc()).all()

    return [
        GpsArtRouteItem(
            id=route.id,
            name=route.name,
            distance_km=round(float(route.distance_km), 2),
            city=route.city or "Hà Nội",
            icon_key=route.icon_key or "star",
            points=[RoutePoint(**pt) for pt in parse_route_points(route.points_json)],
        )
        for route in routes
    ]
