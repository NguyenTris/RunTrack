from datetime import datetime
from typing import List, Literal, Optional, Union

from pydantic import BaseModel, EmailStr, Field


class AdminDailyStat(BaseModel):
    date: str
    activities_count: int
    distance_km: float
    duration_seconds: int = 0
    calories_burned: int = 0
    active_users: int = 0


class AdminTopRunner(BaseModel):
    user_id: int
    full_name: str
    email: str
    total_distance_km: float
    activities_count: int
    total_duration_seconds: int = 0
    avg_pace_seconds: int = 0
    total_calories: int = 0


class AdminPeriodMetrics(BaseModel):
    active_users: int = 0
    activities_count: int = 0
    total_distance_km: float = 0.0
    total_duration_seconds: int = 0
    total_calories: int = 0
    avg_distance_km: float = 0.0
    weighted_avg_pace_seconds: int = 0


class AdminPeriodGrowth(BaseModel):
    active_users_pct: Optional[float] = None
    activities_pct: Optional[float] = None
    distance_pct: Optional[float] = None
    calories_pct: Optional[float] = None


class AdminStatsResponse(BaseModel):
    total_users: int
    total_activities: int
    total_distance_km: float
    total_calories: int
    total_clubs: int
    period_start: str
    period_end: str
    period_days: int
    period_metrics: AdminPeriodMetrics
    previous_period_metrics: AdminPeriodMetrics
    growth_pct: AdminPeriodGrowth
    daily_stats: List[AdminDailyStat]
    top_runners: List[AdminTopRunner]


class AdminUserItem(BaseModel):
    id: int
    email: str
    full_name: str
    role: str
    height_cm: Optional[float] = None
    weight_kg: Optional[float] = None
    weekly_goal_km: float = 40.0
    activities_count: int = 0
    total_distance_km: float = 0.0
    created_at: Optional[str] = None


class AdminUsersPageResponse(BaseModel):
    items: List[AdminUserItem]
    total: int
    page: int
    limit: int
    total_pages: int


class AdminUserCreate(BaseModel):
    email: EmailStr
    password: str = Field(..., min_length=6)
    full_name: str = Field(..., min_length=1, max_length=100)
    role: Literal["user", "admin"] = "user"
    height_cm: Optional[float] = Field(default=None, gt=0, le=300)
    weight_kg: Optional[float] = Field(default=None, gt=0, le=500)
    weekly_goal_km: float = Field(default=40.0, gt=0)


class AdminUserUpdate(BaseModel):
    full_name: Optional[str] = Field(default=None, min_length=1, max_length=100)
    role: Optional[Literal["user", "admin"]] = None
    height_cm: Optional[float] = Field(default=None, gt=0, le=300)
    weight_kg: Optional[float] = Field(default=None, gt=0, le=500)
    weekly_goal_km: Optional[float] = Field(default=None, gt=0)
    new_password: Optional[str] = Field(default=None, min_length=6)


class AdminActivityItem(BaseModel):
    id: str
    user_id: int
    user_email: str
    user_full_name: str
    title: str
    activity_type: str = "Ngoài trời"
    distance_km: float
    duration_seconds: int
    avg_pace_seconds: int
    calories_burned: int
    avg_heart_rate: Optional[int] = None
    start_time: str


class AdminActivitiesPageResponse(BaseModel):
    items: List[AdminActivityItem]
    total: int
    page: int
    limit: int
    total_pages: int


class AdminActivityCreate(BaseModel):
    user_id: int = Field(..., ge=1)
    title: str = Field(default="Buổi chạy bộ", min_length=1, max_length=150)
    activity_type: str = Field(default="Ngoài trời", min_length=1, max_length=50)
    distance_km: float = Field(..., gt=0)
    duration_seconds: int = Field(..., gt=0)
    avg_pace_seconds: Optional[int] = Field(default=None, ge=0)
    calories_burned: Optional[int] = Field(default=None, ge=0)
    avg_heart_rate: Optional[int] = Field(default=None, ge=30, le=250)
    start_time: Optional[datetime] = None


class AdminActivityUpdate(BaseModel):
    title: Optional[str] = Field(default=None, min_length=1, max_length=150)
    activity_type: Optional[str] = Field(default=None, min_length=1, max_length=50)
    distance_km: Optional[float] = Field(default=None, gt=0)
    duration_seconds: Optional[int] = Field(default=None, gt=0)
    avg_pace_seconds: Optional[int] = Field(default=None, ge=0)
    calories_burned: Optional[int] = Field(default=None, ge=0)
    avg_heart_rate: Optional[int] = Field(default=None, ge=30, le=250)
    start_time: Optional[datetime] = None


class AdminClubItem(BaseModel):
    club_id: int
    name: str
    description: str
    member_count: int
    is_joined: bool = False
    created_at: Optional[str] = None


class AdminClubsPageResponse(BaseModel):
    items: List[AdminClubItem]
    total: int
    page: int
    limit: int
    total_pages: int


class AdminClubCreate(BaseModel):
    name: str = Field(..., min_length=1, max_length=120)
    description: str = Field(default="", max_length=1000)


class AdminClubUpdate(BaseModel):
    name: Optional[str] = Field(default=None, min_length=1, max_length=120)
    description: Optional[str] = Field(default=None, max_length=1000)


class AdminClubMemberItem(BaseModel):
    user_id: int
    email: str
    full_name: str
    role: str = "member"
    joined_at: Optional[str] = None


class AdminClubMemberAdd(BaseModel):
    user_id: int = Field(..., ge=1)
    role: Literal["member", "admin"] = "member"


class AdminBulkDeleteIntRequest(BaseModel):
    ids: List[int] = Field(..., min_length=1, max_length=200)


class AdminBulkDeleteStrRequest(BaseModel):
    ids: List[str] = Field(..., min_length=1, max_length=200)


class AdminBulkDeleteResponse(BaseModel):
    deleted_count: int
    skipped_ids: List[Union[int, str]] = Field(default_factory=list)
    message: str
