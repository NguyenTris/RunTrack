from typing import Optional

import httpx

from road_routing import compute_match_score, compute_path_distance_km, haversine_km
from route_optimizer import (
    douglas_peucker_m, haversine_m, preserve_road_geometry,
    prune_redundant_segments, scale_shape_coords, select_best_osrm_route,
)
from schemas import RoutePoint

AUTO_CLOSE_DISTANCE_KM = 0.12
MIN_LOOP_LENGTH_KM = 0.20
MAX_AVG_WAYPOINT_DIST_M = 35.0
MAX_SINGLE_WAYPOINT_DIST_M = 65.0
OSRM_MATCH_BASE_URL = "https://router.project-osrm.org/match/v1/foot"
OSRM_ROUTE_BASE_URL = "https://router.project-osrm.org/route/v1/foot"

_MAX_TRACEPOINT_DIST_M = 60.0
_MIN_SNAPPED_DISTANCE_M = 30.0
_MIN_SNAP_GAP_M = 8.0
_MAX_SCALE_ITERATIONS = 4
_TARGET_TOLERANCE_RATIO = 0.08
_MIN_SCALE_FACTOR = 0.35
_MAX_SCALE_FACTOR = 3.0
_REJECT_REASON = (
    "Không tìm thấy đường đi bộ gần nét vẽ "
    "(hãy vẽ gần đường phố hơn hoặc tắt Snap-to-Road)"
)


def _sample_even_waypoints(
    coords: list[tuple[float, float]], max_waypoints: int
) -> list[tuple[float, float]]:
    if max_waypoints < 2 or len(coords) <= max_waypoints:
        return coords
    step = (len(coords) - 1) / float(max_waypoints - 1)
    sampled = [coords[int(round(i * step))] for i in range(max_waypoints - 1)]
    sampled.append(coords[-1])
    return sampled


def simplify_douglas_peucker(
    coords: list[tuple[float, float]], epsilon_km: float = 0.025, max_waypoints: int = 30
) -> list[tuple[float, float]]:
    """Rút gọn nét vẽ bằng Douglas-Peucker, ưu tiên giữ đỉnh góc nhọn trước khi lấy mẫu đều."""
    if len(coords) <= 2:
        return list(coords)
    tol_m = max(0.0, epsilon_km) * 1000.0
    reduced = douglas_peucker_m(coords, tol_m)
    step_tol = max(tol_m, 1.0)
    min_keep = min(3, max_waypoints)
    for _ in range(5):
        if len(reduced) <= max_waypoints:
            break
        step_tol *= 2.0
        candidate = douglas_peucker_m(coords, step_tol)
        if len(candidate) < min_keep:
            break
        reduced = candidate
    return _sample_even_waypoints(reduced, max_waypoints)


def should_auto_close_loop(coords: list[tuple[float, float]]) -> bool:
    """Kiểm tra nét vẽ đủ dài và đầu/cuối đủ gần nhau để tự động khép vòng."""
    if len(coords) < 4 or compute_path_distance_km(coords) < MIN_LOOP_LENGTH_KM:
        return False
    gap_km = haversine_km(coords[0][0], coords[0][1], coords[-1][0], coords[-1][1])
    return gap_km <= AUTO_CLOSE_DISTANCE_KM


def apply_auto_close(coords: list[tuple[float, float]]) -> tuple[list[tuple[float, float]], bool]:
    """Tự động nối điểm đầu vào cuối nếu nét vẽ đủ điều kiện khép vòng."""
    if not should_auto_close_loop(coords):
        return list(coords), False
    if coords[0] == coords[-1]:
        return list(coords), True
    return list(coords) + [coords[0]], True


def is_within_road_proximity(waypoint_distances_m: list[float]) -> bool:
    """Xác thực các điểm neo nằm trong ngưỡng khoảng cách tới mạng lưới đường phố."""
    if not waypoint_distances_m or max(waypoint_distances_m) > MAX_SINGLE_WAYPOINT_DIST_M:
        return False
    return (sum(waypoint_distances_m) / float(len(waypoint_distances_m))) <= MAX_AVG_WAYPOINT_DIST_M


def _dedupe_snapped_waypoints(
    snapped: list[tuple[float, float]], is_closed: bool
) -> list[tuple[float, float]]:
    if len(snapped) <= 2:
        return snapped
    deduped: list[tuple[float, float]] = [snapped[0]]
    for pt in snapped[1:-1]:
        if haversine_m(deduped[-1][0], deduped[-1][1], pt[0], pt[1]) >= _MIN_SNAP_GAP_M:
            deduped.append(pt)
    last_pt = snapped[-1]
    if is_closed:
        if deduped[-1] != deduped[0]:
            deduped.append(deduped[0])
    elif haversine_m(deduped[-1][0], deduped[-1][1], last_pt[0], last_pt[1]) >= _MIN_SNAP_GAP_M:
        deduped.append(last_pt)
    return deduped


def _extract_matched_tracepoints(
    payload: dict, is_closed: bool
) -> Optional[list[tuple[float, float]]]:
    if payload.get("code") != "Ok":
        return None
    snapped: list[tuple[float, float]] = []
    for tp in payload.get("tracepoints") or []:
        if tp is None or float(tp.get("distance", 999.0)) > _MAX_TRACEPOINT_DIST_M:
            continue
        loc = tp.get("location") or []
        if len(loc) >= 2:
            snapped.append((round(float(loc[1]), 6), round(float(loc[0]), 6)))
    if len(snapped) < 2:
        return None
    deduped = _dedupe_snapped_waypoints(snapped, is_closed)
    return deduped if len(set(deduped)) >= 2 else None


async def _match_trace_waypoints(
    client: httpx.AsyncClient, waypoints: list[tuple[float, float]]
) -> list[tuple[float, float]]:
    if len(waypoints) < 3:
        return waypoints
    coord_str = ";".join(f"{lon},{lat}" for lat, lon in waypoints)
    url = f"{OSRM_MATCH_BASE_URL}/{coord_str}"
    params = {"overview": "full", "geometries": "geojson", "tidy": "true", "gaps": "ignore"}
    try:
        res = await client.get(url, params=params)
        if res.status_code != 200:
            return waypoints
        matched = _extract_matched_tracepoints(res.json(), waypoints[0] == waypoints[-1])
        return matched if matched is not None else waypoints
    except Exception:
        return waypoints


def _parse_route_response(
    payload: dict,
    route_mode: str = "shortest",
    direct_distance_m: float = 0.0,
    prune_redundant: bool = True,
) -> Optional[tuple[float, list[RoutePoint], int]]:
    if payload.get("code") != "Ok":
        return None
    routes = payload.get("routes") or []
    if not routes:
        return None
    wp_dists = [float(wp.get("distance", 0.0)) for wp in (payload.get("waypoints") or [])]
    if not is_within_road_proximity(wp_dists):
        return None
    chosen = select_best_osrm_route(routes, route_mode, direct_distance_m)
    distance_m = float(chosen.get("distance") or 0.0)
    raw_coords = (chosen.get("geometry") or {}).get("coordinates") or []
    if distance_m < _MIN_SNAPPED_DISTANCE_M or len(raw_coords) < 2:
        return None
    lat_lon = [(float(pt[1]), float(pt[0])) for pt in raw_coords if len(pt) >= 2]
    if len(lat_lon) < 2:
        return None
    pruned_count = 0
    if prune_redundant:
        lat_lon, pruned_count = prune_redundant_segments(lat_lon)
        if pruned_count > 0:
            distance_m = compute_path_distance_km(lat_lon) * 1000.0
    if distance_m < _MIN_SNAPPED_DISTANCE_M or len(lat_lon) < 2:
        return None
    return distance_m, preserve_road_geometry(lat_lon), pruned_count


async def fetch_osrm_snapped_route(
    client: httpx.AsyncClient,
    waypoints: list[tuple[float, float]],
    route_mode: str = "shortest",
    prune_redundant: bool = True,
) -> Optional[tuple[float, list[RoutePoint], int]]:
    """Bám nét vẽ vào đường đi bộ OSRM qua /match rồi dựng tuyến tối ưu bằng /route."""
    if len(waypoints) < 2:
        return None
    route_waypoints = await _match_trace_waypoints(client, waypoints)
    coord_str = ";".join(f"{lon},{lat}" for lat, lon in route_waypoints)
    url = f"{OSRM_ROUTE_BASE_URL}/{coord_str}"
    params = {
        "overview": "full", "geometries": "geojson",
        "continue_straight": "false", "alternatives": "true", "steps": "true",
    }
    direct_m = compute_path_distance_km(route_waypoints) * 1000.0
    try:
        res = await client.get(url, params=params)
        if res.status_code != 200:
            return None
        return _parse_route_response(res.json(), route_mode, direct_m, prune_redundant)
    except Exception:
        return None


async def _invoke_fetch_snapped(
    client: httpx.AsyncClient,
    waypoints: list[tuple[float, float]],
    route_mode: str,
    prune_redundant: bool,
) -> Optional[tuple[float, list[RoutePoint], int]]:
    if route_mode == "shortest" and prune_redundant:
        raw = await fetch_osrm_snapped_route(client, waypoints)
    else:
        raw = await fetch_osrm_snapped_route(
            client, waypoints, route_mode=route_mode, prune_redundant=prune_redundant
        )
    if raw is None:
        return None
    if len(raw) == 2:
        return raw[0], raw[1], 0
    return raw


def _prepare_waypoints(
    coords: list[tuple[float, float]], closed_loop: bool
) -> list[tuple[float, float]]:
    waypoints = simplify_douglas_peucker(coords)
    if closed_loop and waypoints and waypoints[-1] != waypoints[0]:
        waypoints.append(waypoints[0])
    return waypoints


async def _route_with_target_distance(
    client: httpx.AsyncClient,
    base_coords: list[tuple[float, float]],
    closed_loop: bool,
    target_distance_km: float,
    prune_redundant: bool,
) -> Optional[tuple[float, list[RoutePoint], int]]:
    """Hiệu chỉnh co giãn tối đa 4 vòng để giữ hình vẽ bám đường thật và khớp target_distance_km."""
    best: Optional[tuple[float, list[RoutePoint], int]] = None
    best_diff = float("inf")
    cumulative_scale = 1.0
    for _ in range(_MAX_SCALE_ITERATIONS):
        scaled = (
            base_coords
            if abs(cumulative_scale - 1.0) < 1e-4
            else scale_shape_coords(base_coords, cumulative_scale)
        )
        waypoints = _prepare_waypoints(scaled, closed_loop)
        if len(waypoints) < 2:
            break
        routed = await _invoke_fetch_snapped(client, waypoints, "shape_distance", prune_redundant)
        if routed is None:
            break
        actual_km = routed[0] / 1000.0
        diff = abs(actual_km - target_distance_km)
        if diff < best_diff:
            best_diff = diff
            best = routed
        if actual_km <= 0.0 or (diff / target_distance_km) <= _TARGET_TOLERANCE_RATIO:
            break
        step_ratio = max(_MIN_SCALE_FACTOR, min(_MAX_SCALE_FACTOR, target_distance_km / actual_km))
        cumulative_scale = max(_MIN_SCALE_FACTOR, min(_MAX_SCALE_FACTOR, cumulative_scale * step_ratio))
    return best


def _build_optimization_note(
    route_mode: str, pruned_segments: int, target_distance_km: Optional[float]
) -> str:
    mode_labels = {
        "shortest": "Ưu tiên đường ngắn nhất bám đường thật",
        "low_traffic": "Ưu tiên đường ít xe cộ / đi bộ",
        "shape_distance": "Giữ hình vẽ & hiệu chỉnh độ dài mục tiêu",
    }
    note = mode_labels.get(route_mode, mode_labels["shortest"])
    if target_distance_km is not None and route_mode == "shape_distance":
        note = f"{note} ({target_distance_km:.1f} km)"
    if pruned_segments > 0:
        note = f"{note}; đã cắt bỏ {pruned_segments} đoạn thừa"
    return note


def _build_draw_response(
    route_name: str, area_name: str, distance_km: float, snapped: bool,
    match_score: int, closed_loop: bool, points: list[RoutePoint],
    reason: Optional[str] = None, route_mode: str = "shortest",
    pruned_segments: int = 0, target_distance_km: Optional[float] = None,
    optimization_note: Optional[str] = None,
) -> dict:
    return {
        "id": 9001, "name": route_name, "distance_km": distance_km,
        "city": area_name, "icon_key": "pencil", "snapped": snapped,
        "match_score": match_score, "closed_loop": closed_loop, "reason": reason,
        "route_mode": route_mode, "pruned_segments": pruned_segments,
        "target_distance_km": target_distance_km, "optimization_note": optimization_note,
        "points": points,
    }


async def match_drawn_route(
    points: list[RoutePoint], snap_to_road: bool = True,
    name: Optional[str] = None, city_label: Optional[str] = None,
    route_mode: str = "shortest", target_distance_km: Optional[float] = None,
    prune_redundant: bool = True,
) -> dict:
    """Khớp nét vẽ tay lên mạng lưới đường phố OSRM hoặc trả về tuyến vẽ tự do."""
    cleaned = [(round(pt.lat, 6), round(pt.lng, 6)) for pt in points]
    closed_coords, closed_loop = apply_auto_close(cleaned)
    route_name = (name or "").strip() or "Tuyến vẽ tay của bạn"
    area_name = (city_label or "").strip() or "Gần vị trí của bạn"
    raw_km = compute_path_distance_km(closed_coords)

    if not snap_to_road:
        raw_pts = [RoutePoint(lat=la, lng=lo) for la, lo in closed_coords]
        return _build_draw_response(
            route_name, area_name, round(raw_km, 2), False, 100, closed_loop, raw_pts,
            route_mode=route_mode, target_distance_km=target_distance_km,
            optimization_note="Chế độ vẽ tự do (không bám đường)",
        )

    routed = None
    headers = {"User-Agent": "RunTrackBackend/1.0"}
    async with httpx.AsyncClient(timeout=8.0, headers=headers) as client:
        if route_mode == "shape_distance" and target_distance_km is not None:
            routed = await _route_with_target_distance(
                client, closed_coords, closed_loop, target_distance_km, prune_redundant
            )
        else:
            waypoints = _prepare_waypoints(closed_coords, closed_loop)
            if len(waypoints) >= 2:
                routed = await _invoke_fetch_snapped(
                    client, waypoints, route_mode, prune_redundant
                )

    if routed is None:
        return _build_draw_response(
            route_name, area_name, 0.0, False, 0, closed_loop, [], _REJECT_REASON,
            route_mode=route_mode, target_distance_km=target_distance_km,
        )

    dist_m, snapped_points, pruned_count = routed
    actual_km = dist_m / 1000.0
    score = compute_match_score(raw_km, actual_km, True)
    note = _build_optimization_note(route_mode, pruned_count, target_distance_km)
    return _build_draw_response(
        route_name, area_name, round(actual_km, 2), True, score, closed_loop, snapped_points,
        route_mode=route_mode, pruned_segments=pruned_count,
        target_distance_km=target_distance_km, optimization_note=note,
    )
