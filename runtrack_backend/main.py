from contextlib import asynccontextmanager
from datetime import datetime, timedelta, timezone
import os
import secrets
import uuid
from typing import List, Optional

from fastapi import Depends, FastAPI, File, HTTPException, Query, Security, UploadFile, status
from fastapi.middleware.cors import CORSMiddleware
from fastapi.security import HTTPAuthorizationCredentials
from fastapi.staticfiles import StaticFiles
from sqlalchemy import String, cast, or_
from sqlalchemy.orm import Session

from google.auth.transport import requests as google_requests
from google.oauth2 import id_token as google_id_token

from admin_routes import router as admin_router
from chat_routes import router as chat_router
from chat_ws import router as chat_ws_router
from friend_routes import router as friend_router
from gps_art_routes import router as gps_art_router
from auth import (
    GOOGLE_CLIENT_ID,
    bearer_scheme,
    create_access_token,
    decode_token_payload,
    extract_credentials_token,
    get_current_user,
    get_password_hash,
    revoke_token,
    verify_password,
)
from community_routes import router as community_router
from database import Base, SessionLocal, engine, get_db
from models import ActivityDB, PasswordResetTokenDB, UserDB, UserProfileDB
from progress_routes import router as progress_router
from seed import seed_database
from schemas import (
    ActivityCreate,
    ActivityItem,
    AuthTokenResponse,
    ForgotPassword,
    ForgotPasswordResponse,
    FriendResponse,
    GoogleLoginRequest,
    HomeStatsResponse,
    PasswordChange,
    ResetPasswordRequest,
    UserLogin,
    UserProfileResponse,
    UserProfileUpdate,
    UserRegister,
    UserResponse,
    WeatherResponse,
    WeeklyActivitiesResponse,
)
from services import (
    VN_TZ,
    build_user_profile_response,
    build_weekly_activities_response,
    ensure_activities_extra_columns,
    ensure_activities_route_points_column,
    ensure_club_members_role_column,
    ensure_clubs_created_at_column,
    ensure_clubs_owner_id_column,
    ensure_users_avatar_url_column,
    ensure_users_role_column,
    ensure_utc,
    fetch_weather_and_aqi,
    get_week_activities,
    serialize_route_points,
    to_activity_item,
)


@asynccontextmanager
async def lifespan(_app: FastAPI):
    """Đảm bảo các bảng ORM, cột migration và dữ liệu mẫu sẵn sàng khi khởi động."""
    Base.metadata.create_all(bind=engine)
    ensure_users_role_column(engine)
    ensure_activities_route_points_column(engine)
    ensure_activities_extra_columns(engine)
    ensure_users_avatar_url_column(engine)
    ensure_clubs_created_at_column(engine)
    ensure_clubs_owner_id_column(engine)
    ensure_club_members_role_column(engine)
    os.makedirs("uploads/avatars", exist_ok=True)
    if os.getenv("AUTO_SEED_DEMO", "false").strip().lower() == "true":
        db = SessionLocal()
        try:
            seed_database(db)
        finally:
            db.close()
    yield


app = FastAPI(title="RunTrack Backend API (SQL Schema)", lifespan=lifespan)

os.makedirs("uploads/avatars", exist_ok=True)
app.mount("/uploads/avatars", StaticFiles(directory="uploads/avatars"), name="avatars")

_raw_origins = os.getenv("CORS_ORIGINS", "*").strip()
_cors_origins = ["*"] if _raw_origins == "*" else [o.strip() for o in _raw_origins.split(",") if o.strip()]
app.add_middleware(
    CORSMiddleware,
    allow_origins=_cors_origins,
    allow_credentials=_cors_origins != ["*"],
    allow_methods=["*"],
    allow_headers=["*"],
)
app.include_router(admin_router)
app.include_router(progress_router)
app.include_router(community_router)
app.include_router(chat_router)
app.include_router(chat_ws_router)
app.include_router(friend_router)
app.include_router(gps_art_router)


@app.post("/auth/register")
async def register(data: UserRegister, db: Session = Depends(get_db)):
    existing_user = db.query(UserDB).filter(UserDB.email == data.email).first()
    if existing_user:
        raise HTTPException(status_code=400, detail="Email đã được đăng ký hệ thống")

    new_user = UserDB(email=data.email, password_hash=get_password_hash(data.password))
    db.add(new_user)
    db.commit()
    db.refresh(new_user)

    new_profile = UserProfileDB(
        user_id=new_user.id,
        full_name=data.full_name,
        height_cm=175.0,
        weight_kg=70.0,
        weekly_goal_km=40.0,
    )
    db.add(new_profile)
    db.commit()

    return {"message": "Đăng ký thành công", "user": data.email}


@app.post("/auth/login", response_model=AuthTokenResponse)
async def login(data: UserLogin, db: Session = Depends(get_db)):
    user = db.query(UserDB).filter(UserDB.email == data.email).first()
    if not user or not verify_password(data.password, user.password_hash):
        raise HTTPException(status_code=401, detail="Email hoặc mật khẩu không chính xác")

    access_token = create_access_token(data={"sub": user.email})
    profile = db.query(UserProfileDB).filter(UserProfileDB.user_id == user.id).first()
    full_name = profile.full_name if profile and profile.full_name else user.email.split("@")[0]
    avatar = getattr(user, "avatar_url", None) or (profile.avatar_url if profile else None)
    return {
        "access_token": access_token,
        "token_type": "bearer",
        "user": {
            "id": user.id,
            "email": user.email,
            "full_name": full_name,
            "avatar_url": avatar,
        },
    }


@app.post("/auth/google", response_model=AuthTokenResponse)
async def google_login(data: GoogleLoginRequest, db: Session = Depends(get_db)):
    try:
        id_info = google_id_token.verify_oauth2_token(
            data.id_token,
            google_requests.Request(),
            GOOGLE_CLIENT_ID,
        )
    except Exception:
        raise HTTPException(
            status_code=401,
            detail="Google id_token không hợp lệ hoặc đã hết hạn",
        )

    email = id_info.get("email")
    if not email:
        raise HTTPException(status_code=401, detail="Google token không chứa email")

    name = id_info.get("name")
    picture = id_info.get("picture")

    user = db.query(UserDB).filter(UserDB.email == email).first()
    if not user:
        random_pwd = uuid.uuid4().hex
        user = UserDB(
            email=email,
            password_hash=get_password_hash(random_pwd),
            avatar_url=picture,
        )
        db.add(user)
        db.commit()
        db.refresh(user)

        full_name = name or email.split("@")[0]
        profile = UserProfileDB(
            user_id=user.id,
            full_name=full_name,
            avatar_url=picture,
            height_cm=175.0,
            weight_kg=70.0,
            weekly_goal_km=40.0,
        )
        db.add(profile)
        db.commit()

    profile = db.query(UserProfileDB).filter(UserProfileDB.user_id == user.id).first()
    full_name = profile.full_name if (profile and profile.full_name) else (name or user.email.split("@")[0])
    avatar_url = getattr(user, "avatar_url", None) or (profile.avatar_url if profile else picture)

    access_token = create_access_token(data={"sub": user.email})
    return {
        "access_token": access_token,
        "token_type": "bearer",
        "user": {
            "id": user.id,
            "email": user.email,
            "full_name": full_name,
            "avatar_url": avatar_url,
        },
    }


@app.post("/auth/logout")
async def logout(
    credentials: Optional[HTTPAuthorizationCredentials] = Security(bearer_scheme),
    db: Session = Depends(get_db),
):
    token = extract_credentials_token(credentials)
    decode_token_payload(token)
    revoke_token(token, db)
    return {"message": "Đăng xuất thành công"}


@app.put("/auth/change-password")
async def change_password(
    data: PasswordChange,
    current_user: UserDB = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    if not verify_password(data.old_password, current_user.password_hash):
        raise HTTPException(status_code=400, detail="Mật khẩu hiện tại không chính xác")

    current_user.password_hash = get_password_hash(data.new_password)
    db.commit()
    return {"message": "Đổi mật khẩu thành công"}


@app.post("/auth/forgot-password", response_model=ForgotPasswordResponse)
async def forgot_password(data: ForgotPassword, db: Session = Depends(get_db)):
    user = db.query(UserDB).filter(UserDB.email == data.email).first()
    demo_otp: Optional[str] = None
    if user:
        otp = f"{secrets.randbelow(1000000):06d}"
        expires_at = datetime.now(timezone.utc).replace(tzinfo=None) + timedelta(minutes=10)
        db.add(PasswordResetTokenDB(user_id=user.id, otp_code=otp, expires_at=expires_at, used=0))
        db.commit()
        if os.getenv("DEMO_MODE", "true").strip().lower() == "true":
            demo_otp = otp
    return ForgotPasswordResponse(
        message=f"Hướng dẫn đặt lại mật khẩu đã được gửi tới {data.email}",
        demo_otp=demo_otp,
    )


@app.post("/auth/reset-password")
async def reset_password(data: ResetPasswordRequest, db: Session = Depends(get_db)):
    user = db.query(UserDB).filter(UserDB.email == data.email).first()
    if not user:
        raise HTTPException(status_code=400, detail="Mã OTP không hợp lệ hoặc đã hết hạn")
    now_naive = datetime.now(timezone.utc).replace(tzinfo=None)
    token_row = (
        db.query(PasswordResetTokenDB)
        .filter(
            PasswordResetTokenDB.user_id == user.id,
            PasswordResetTokenDB.otp_code == data.otp.strip(),
            PasswordResetTokenDB.used == 0,
            PasswordResetTokenDB.expires_at >= now_naive,
        )
        .order_by(PasswordResetTokenDB.id.desc())
        .first()
    )
    if not token_row:
        raise HTTPException(status_code=400, detail="Mã OTP không hợp lệ hoặc đã hết hạn")
    user.password_hash = get_password_hash(data.new_password)
    token_row.used = 1
    db.commit()
    return {"message": "Đặt lại mật khẩu thành công"}


@app.get("/user/profile", response_model=UserProfileResponse)
async def get_user_profile(
    current_user: UserDB = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    profile = db.query(UserProfileDB).filter(UserProfileDB.user_id == current_user.id).first()
    return build_user_profile_response(current_user, profile, db)


@app.put("/user/profile", response_model=UserProfileResponse)
async def update_user_profile(
    data: UserProfileUpdate,
    current_user: UserDB = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    profile = db.query(UserProfileDB).filter(UserProfileDB.user_id == current_user.id).first()
    if not profile:
        profile = UserProfileDB(user_id=current_user.id)
        db.add(profile)

    if data.full_name is not None:
        profile.full_name = data.full_name
    if data.height is not None:
        profile.height_cm = data.height
    if data.weight is not None:
        profile.weight_kg = data.weight
    if data.weekly_goal_km is not None:
        profile.weekly_goal_km = data.weekly_goal_km
    db.commit()
    db.refresh(profile)

    return build_user_profile_response(current_user, profile, db)


@app.get("/users/me", response_model=UserResponse)
async def get_current_user_info(
    current_user: UserDB = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    profile = db.query(UserProfileDB).filter(UserProfileDB.user_id == current_user.id).first()
    full_name = profile.full_name if profile and profile.full_name else current_user.email.split("@")[0]
    avatar = getattr(current_user, "avatar_url", None) or (profile.avatar_url if profile else None)
    return UserResponse(
        id=current_user.id,
        email=current_user.email,
        full_name=full_name,
        avatar_url=avatar,
    )


@app.post("/users/me/avatar", response_model=UserResponse)
async def upload_user_avatar(
    file: UploadFile = File(...),
    current_user: UserDB = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    filename = file.filename or ""
    ext = os.path.splitext(filename)[1].lower()
    if ext not in [".jpg", ".jpeg", ".png", ".webp"] and not (file.content_type and file.content_type.startswith("image/")):
        raise HTTPException(
            status_code=400,
            detail="Định dạng ảnh không hợp lệ (chấp nhận jpg, png, webp)",
        )
    if not ext:
        ext = ".png"

    os.makedirs("uploads/avatars", exist_ok=True)
    saved_filename = f"avatar_{current_user.id}_{uuid.uuid4().hex[:8]}{ext}"
    file_path = os.path.join("uploads/avatars", saved_filename)

    content = await file.read()
    with open(file_path, "wb") as f:
        f.write(content)

    avatar_url = f"/uploads/avatars/{saved_filename}"

    current_user.avatar_url = avatar_url
    profile = db.query(UserProfileDB).filter(UserProfileDB.user_id == current_user.id).first()
    if not profile:
        profile = UserProfileDB(user_id=current_user.id, avatar_url=avatar_url)
        db.add(profile)
    else:
        profile.avatar_url = avatar_url

    db.commit()
    db.refresh(current_user)

    full_name = profile.full_name if profile and profile.full_name else current_user.email.split("@")[0]
    return UserResponse(
        id=current_user.id,
        email=current_user.email,
        full_name=full_name,
        avatar_url=avatar_url,
    )


@app.get("/dashboard/home-stats", response_model=HomeStatsResponse)
async def get_home_stats(
    current_user: UserDB = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    profile = db.query(UserProfileDB).filter(UserProfileDB.user_id == current_user.id).first()
    goal_km = float(profile.weekly_goal_km) if profile and profile.weekly_goal_km else 40.0

    _, weekly_activities = get_week_activities(current_user.id, db)
    total_km = round(sum(float(act.distance_km) for act in weekly_activities), 2)
    percentage = int((total_km / goal_km) * 100) if goal_km > 0 else 0

    active_days = []
    for act in weekly_activities:
        if act.start_time:
            run_dt = ensure_utc(act.start_time).astimezone(VN_TZ)
            iso_wd = run_dt.isoweekday()
            mapped_day = iso_wd + 1 if iso_wd <= 7 else 2
            if mapped_day not in active_days:
                active_days.append(mapped_day)

    return HomeStatsResponse(
        total_distance_km=total_km,
        weekly_goal_km=goal_km,
        completion_percentage=percentage,
        active_days=active_days,
    )


@app.get("/dashboard/recent-activities", response_model=List[ActivityItem])
async def get_recent_activities(
    limit: int = Query(default=5, ge=1, le=50),
    current_user: UserDB = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    activities = (
        db.query(ActivityDB)
        .filter(ActivityDB.user_id == current_user.id)
        .order_by(ActivityDB.start_time.desc())
        .limit(limit)
        .all()
    )
    return [to_activity_item(act) for act in activities]


@app.get("/activities", response_model=List[ActivityItem])
async def get_user_activities(
    q: Optional[str] = Query(default=None),
    search: Optional[str] = Query(default=None),
    activity_type: Optional[str] = Query(default=None),
    page: int = Query(default=1, ge=1),
    limit: int = Query(default=50, ge=1, le=100),
    current_user: UserDB = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    query_text = (q or search or "").strip()
    stmt = db.query(ActivityDB).filter(ActivityDB.user_id == current_user.id)
    if query_text:
        pattern = f"%{query_text}%"
        stmt = stmt.filter(
            or_(
                ActivityDB.title.ilike(pattern),
                ActivityDB.activity_type.ilike(pattern),
                cast(ActivityDB.start_time, String).ilike(pattern),
            )
        )
    if activity_type and activity_type.strip() and activity_type.strip().lower() != "tất cả":
        stmt = stmt.filter(ActivityDB.activity_type.ilike(f"%{activity_type.strip()}%"))

    activities = (
        stmt.order_by(ActivityDB.start_time.desc())
        .offset((page - 1) * limit)
        .limit(limit)
        .all()
    )
    return [to_activity_item(act) for act in activities]


@app.post("/activities", response_model=ActivityItem, status_code=status.HTTP_201_CREATED)
async def create_activity(
    data: ActivityCreate,
    current_user: UserDB = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    avg_pace = (
        data.avg_pace_seconds
        if data.avg_pace_seconds is not None
        else int(data.duration_seconds / data.distance_km)
    )
    calories = (
        data.calories_burned
        if data.calories_burned is not None
        else int(data.distance_km * 65)
    )
    start_time_utc = ensure_utc(data.start_time) if data.start_time else datetime.now(timezone.utc)

    activity = ActivityDB(
        user_id=current_user.id,
        title=data.title,
        activity_type=data.activity_type or "Ngoài trời",
        distance_km=data.distance_km,
        duration_seconds=data.duration_seconds,
        avg_pace_seconds=avg_pace,
        calories_burned=calories,
        avg_heart_rate=data.avg_heart_rate or 145,
        start_time=start_time_utc,
        route_points=serialize_route_points(data.route_points),
    )
    db.add(activity)
    db.commit()
    db.refresh(activity)
    return to_activity_item(activity)


@app.get("/activities/weekly", response_model=WeeklyActivitiesResponse)
async def get_weekly_activities(
    current_user: UserDB = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    return build_weekly_activities_response(current_user.id, db)


@app.get("/activities/{activity_id}", response_model=ActivityItem)
async def get_activity_by_id(
    activity_id: int,
    current_user: UserDB = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    activity = (
        db.query(ActivityDB)
        .filter(ActivityDB.id == activity_id, ActivityDB.user_id == current_user.id)
        .first()
    )
    if not activity:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Không tìm thấy buổi chạy")
    return to_activity_item(activity)


@app.get("/weather", response_model=WeatherResponse)
async def get_weather(lat: float, lon: float):
    return await fetch_weather_and_aqi(lat, lon)


@app.get("/search/friends", response_model=List[FriendResponse])
async def search_friends(
    q: str = "",
    page: int = Query(default=1, ge=1),
    limit: int = Query(default=10, ge=1, le=50),
    current_user: UserDB = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    query = (
        db.query(UserDB, UserProfileDB)
        .outerjoin(UserProfileDB, UserDB.id == UserProfileDB.user_id)
        .filter(UserDB.id != current_user.id)
    )
    keyword = q.strip()
    if keyword:
        pattern = f"%{keyword}%"
        query = query.filter(
            or_(
                UserProfileDB.full_name.ilike(pattern),
                UserDB.email.ilike(pattern),
            )
        )

    rows = query.order_by(UserDB.id.asc()).offset((page - 1) * limit).limit(limit).all()
    return [
        FriendResponse(
            user_id=user.id,
            full_name=(profile.full_name if profile and profile.full_name else user.email.split("@")[0]),
            avatar_url=(profile.avatar_url if profile and profile.avatar_url else "https://example.com/default-avatar.jpg"),
            mutual_friends=0,
            friend_status="none",
        )
        for user, profile in rows
    ]
