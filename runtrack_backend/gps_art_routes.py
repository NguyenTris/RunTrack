from typing import Literal, Optional

from fastapi import APIRouter
from pydantic import BaseModel, Field

from drawing_snap import match_drawn_route
from schemas import RoutePoint

router = APIRouter(tags=["Community & GPS Art"])


class MatchDrawingRequest(BaseModel):
    points: list[RoutePoint] = Field(..., min_length=2, max_length=200)
    snap_to_road: bool = True
    name: Optional[str] = Field(default=None, max_length=80)
    city: Optional[str] = Field(default=None, max_length=80)
    route_mode: Literal["shortest", "low_traffic", "shape_distance"] = "shortest"
    target_distance_km: Optional[float] = Field(default=None, ge=0.3, le=50.0)
    prune_redundant: bool = True


class MatchDrawingResponse(BaseModel):
    id: int
    name: str
    distance_km: float
    city: str
    icon_key: str
    snapped: bool
    match_score: int
    closed_loop: bool = False
    reason: Optional[str] = None
    route_mode: str = "shortest"
    pruned_segments: int = 0
    target_distance_km: Optional[float] = None
    optimization_note: Optional[str] = None
    points: list[RoutePoint]


@router.post("/gps-art/match-drawing", response_model=MatchDrawingResponse)
async def match_gps_art_drawing(payload: MatchDrawingRequest):
    """Khớp nét vẽ tay lên đường phố thật hoặc tính cự ly tuyến vẽ tự do."""
    matched = await match_drawn_route(
        payload.points,
        snap_to_road=payload.snap_to_road,
        name=payload.name,
        city_label=payload.city,
        route_mode=payload.route_mode,
        target_distance_km=payload.target_distance_km,
        prune_redundant=payload.prune_redundant,
    )
    return MatchDrawingResponse(**matched)
