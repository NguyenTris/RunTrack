from collections import defaultdict
from datetime import date, datetime, timedelta, timezone
from typing import Optional

from fastapi import HTTPException
from sqlalchemy import func
from sqlalchemy.orm import Session

from admin_schemas import (
    AdminDailyStat,
    AdminPeriodGrowth,
    AdminPeriodMetrics,
    AdminStatsResponse,
    AdminTopRunner,
)
from models import ActivityDB, ClubDB, UserDB, UserProfileDB
from services import VN_TZ, ensure_utc


def resolve_period_dates(
    days: int, from_date: Optional[str], to_date: Optional[str]
) -> tuple[date, date]:
    today_vn = datetime.now(VN_TZ).date()
    try:
        if from_date and to_date:
            start_d = date.fromisoformat(from_date.strip())
            end_d = date.fromisoformat(to_date.strip())
        elif from_date:
            start_d = date.fromisoformat(from_date.strip())
            end_d = start_d + timedelta(days=days - 1)
        elif to_date:
            end_d = date.fromisoformat(to_date.strip())
            start_d = end_d - timedelta(days=days - 1)
        else:
            end_d = today_vn
            start_d = end_d - timedelta(days=days - 1)
    except ValueError as exc:
        raise HTTPException(
            status_code=422, detail="Định dạng ngày không hợp lệ (cần YYYY-MM-DD)"
        ) from exc
    if start_d > end_d:
        raise HTTPException(status_code=422, detail="Ngày bắt đầu phải nhỏ hơn hoặc bằng ngày kết thúc")
    if (end_d - start_d).days + 1 > 366:
        raise HTTPException(status_code=422, detail="Khoảng thời gian thống kê tối đa 366 ngày")
    return start_d, end_d


def _compute_metrics(activities: list[ActivityDB]) -> AdminPeriodMetrics:
    count = len(activities)
    total_km = sum(float(a.distance_km or 0.0) for a in activities)
    total_dur = sum(int(a.duration_seconds or 0) for a in activities)
    total_cal = sum(int(a.calories_burned or 0) for a in activities)
    active_users = len({a.user_id for a in activities})
    avg_dist = round(total_km / count, 2) if count > 0 else 0.0
    weighted_pace = int(round(total_dur / total_km)) if total_km > 0 else 0
    return AdminPeriodMetrics(
        active_users=active_users,
        activities_count=count,
        total_distance_km=round(total_km, 2),
        total_duration_seconds=total_dur,
        total_calories=total_cal,
        avg_distance_km=avg_dist,
        weighted_avg_pace_seconds=weighted_pace,
    )


def _calc_growth_pct(curr: float, prev: float) -> Optional[float]:
    if prev <= 0:
        return 0.0 if curr <= 0 else None
    return round(((curr - prev) / prev) * 100.0, 1)


def _build_daily_stats(
    start_d: date, period_days: int, activities: list[ActivityDB]
) -> list[AdminDailyStat]:
    buckets: dict[str, dict] = {
        (start_d + timedelta(days=i)).isoformat(): {
            "count": 0,
            "distance": 0.0,
            "duration": 0,
            "calories": 0,
            "users": set(),
        }
        for i in range(period_days)
    }
    for act in activities:
        if not act.start_time:
            continue
        day_key = ensure_utc(act.start_time).astimezone(VN_TZ).date().isoformat()
        if day_key in buckets:
            b = buckets[day_key]
            b["count"] += 1
            b["distance"] += float(act.distance_km or 0.0)
            b["duration"] += int(act.duration_seconds or 0)
            b["calories"] += int(act.calories_burned or 0)
            b["users"].add(act.user_id)
    return [
        AdminDailyStat(
            date=day,
            activities_count=v["count"],
            distance_km=round(v["distance"], 2),
            duration_seconds=v["duration"],
            calories_burned=v["calories"],
            active_users=len(v["users"]),
        )
        for day, v in buckets.items()
    ]


def _build_top_runners(
    db: Session, activities: list[ActivityDB], limit: int = 5
) -> list[AdminTopRunner]:
    grouped: dict[int, dict] = defaultdict(lambda: {"count": 0, "km": 0.0, "dur": 0, "cal": 0})
    for act in activities:
        g = grouped[act.user_id]
        g["count"] += 1
        g["km"] += float(act.distance_km or 0.0)
        g["dur"] += int(act.duration_seconds or 0)
        g["cal"] += int(act.calories_burned or 0)
    if not grouped:
        return []
    ranked_ids = sorted(
        grouped.keys(),
        key=lambda uid: (-grouped[uid]["km"], -grouped[uid]["count"], uid),
    )[:limit]
    rows = (
        db.query(UserDB, UserProfileDB)
        .outerjoin(UserProfileDB, UserDB.id == UserProfileDB.user_id)
        .filter(UserDB.id.in_(ranked_ids))
        .all()
    )
    user_map = {u.id: (u, p) for u, p in rows}
    result: list[AdminTopRunner] = []
    for uid in ranked_ids:
        if uid not in user_map:
            continue
        user, profile = user_map[uid]
        g = grouped[uid]
        pace = int(round(g["dur"] / g["km"])) if g["km"] > 0 else 0
        result.append(
            AdminTopRunner(
                user_id=user.id,
                full_name=(profile.full_name if profile and profile.full_name else user.email.split("@")[0]),
                email=user.email,
                total_distance_km=round(g["km"], 2),
                activities_count=g["count"],
                total_duration_seconds=g["dur"],
                avg_pace_seconds=pace,
                total_calories=g["cal"],
            )
        )
    return result


def _split_period_activities(
    db: Session,
    prev_start_utc: datetime,
    start_utc: datetime,
    end_utc: datetime,
) -> tuple[list[ActivityDB], list[ActivityDB]]:
    candidates = (
        db.query(ActivityDB)
        .filter(
            ActivityDB.start_time >= prev_start_utc - timedelta(days=1),
            ActivityDB.start_time <= end_utc + timedelta(days=1),
        )
        .all()
    )
    curr_acts: list[ActivityDB] = []
    prev_acts: list[ActivityDB] = []
    for act in candidates:
        if not act.start_time:
            continue
        ts = ensure_utc(act.start_time)
        if start_utc <= ts < end_utc:
            curr_acts.append(act)
        elif prev_start_utc <= ts < start_utc:
            prev_acts.append(act)
    return curr_acts, prev_acts


def build_admin_stats(
    db: Session,
    days: int = 7,
    from_date: Optional[str] = None,
    to_date: Optional[str] = None,
) -> AdminStatsResponse:
    start_d, end_d = resolve_period_dates(days, from_date, to_date)
    period_days = (end_d - start_d).days + 1
    start_utc = datetime(start_d.year, start_d.month, start_d.day, tzinfo=VN_TZ).astimezone(timezone.utc)
    end_utc = (
        datetime(end_d.year, end_d.month, end_d.day, tzinfo=VN_TZ) + timedelta(days=1)
    ).astimezone(timezone.utc)
    prev_start_utc = start_utc - timedelta(days=period_days)

    totals = db.query(
        func.count(ActivityDB.id),
        func.coalesce(func.sum(ActivityDB.distance_km), 0.0),
        func.coalesce(func.sum(ActivityDB.calories_burned), 0),
    ).first()
    curr_acts, prev_acts = _split_period_activities(db, prev_start_utc, start_utc, end_utc)
    curr_metrics = _compute_metrics(curr_acts)
    prev_metrics = _compute_metrics(prev_acts)
    growth = AdminPeriodGrowth(
        active_users_pct=_calc_growth_pct(curr_metrics.active_users, prev_metrics.active_users),
        activities_pct=_calc_growth_pct(curr_metrics.activities_count, prev_metrics.activities_count),
        distance_pct=_calc_growth_pct(curr_metrics.total_distance_km, prev_metrics.total_distance_km),
        calories_pct=_calc_growth_pct(curr_metrics.total_calories, prev_metrics.total_calories),
    )
    return AdminStatsResponse(
        total_users=db.query(UserDB).count(),
        total_activities=int(totals[0] or 0),
        total_distance_km=round(float(totals[1] or 0.0), 2),
        total_calories=int(totals[2] or 0),
        total_clubs=db.query(ClubDB).count(),
        period_start=start_d.isoformat(),
        period_end=end_d.isoformat(),
        period_days=period_days,
        period_metrics=curr_metrics,
        previous_period_metrics=prev_metrics,
        growth_pct=growth,
        daily_stats=_build_daily_stats(start_d, period_days, curr_acts),
        top_runners=_build_top_runners(db, curr_acts),
    )
