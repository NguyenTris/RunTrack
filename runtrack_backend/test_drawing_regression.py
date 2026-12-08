import drawing_snap
import road_routing
import route_optimizer


def test_prune_keeps_wide_figure_eight_loop():
    """Vòng rộng (~160m chu vi, rộng ngang > 25m) qua cùng ngã tư không bị cắt mất."""
    intersection = (10.8710, 106.8030)
    corner_north = (10.87136, 106.8030)
    corner_apex = (10.87136, 106.80337)
    corner_south = (10.8710, 106.80337)
    route_with_wide_loop = [
        (10.8700, 106.8030),
        intersection,
        corner_north,
        corner_apex,
        corner_south,
        intersection,
        (10.8710, 106.8020),
        (10.8720, 106.8020),
    ]
    loop_perimeter_m = road_routing.compute_path_distance_km(route_with_wide_loop[1:6]) * 1000.0
    assert 140.0 <= loop_perimeter_m <= 180.0

    pruned, pruned_count = route_optimizer.prune_redundant_segments(route_with_wide_loop)
    assert pruned_count == 0
    assert corner_north in pruned
    assert corner_apex in pruned
    assert corner_south in pruned


def test_prune_still_removes_long_narrow_spur():
    """Nhánh cụt hẹp đi-vào-quay-ra (~160m chu vi, lệch ngang < 5m) vẫn bị cắt bỏ."""
    spur_apex = (10.8710, 106.80373)
    route_with_narrow_spur = [
        (10.8700, 106.8030),
        (10.8710, 106.8030),
        (10.87101, 106.80337),
        spur_apex,
        (10.87099, 106.80337),
        (10.8710, 106.80302),
        (10.8720, 106.8030),
        (10.8730, 106.8030),
    ]
    spur_perimeter_m = road_routing.compute_path_distance_km(route_with_narrow_spur[1:6]) * 1000.0
    assert 140.0 <= spur_perimeter_m <= 180.0

    pruned, pruned_count = route_optimizer.prune_redundant_segments(route_with_narrow_spur)
    assert pruned_count >= 1
    assert len(pruned) < len(route_with_narrow_spur)
    assert spur_apex not in pruned


def test_apply_auto_close_does_not_duplicate_already_closed_loop():
    """Vòng đã khép sẵn (>= 0.20 km) trả về closed_loop=True và không nhân đôi điểm đầu."""
    start = (10.8700, 106.8030)
    already_closed = [
        start,
        (10.8710, 106.8030),
        (10.8710, 106.8040),
        (10.8700, 106.8040),
        start,
    ]
    assert road_routing.compute_path_distance_km(already_closed) >= drawing_snap.MIN_LOOP_LENGTH_KM

    result, closed_loop = drawing_snap.apply_auto_close(already_closed)
    assert closed_loop is True
    assert result == already_closed
    assert len(result) == len(already_closed)
    assert result[-1] == start
    assert result[-2] != start


def _build_zigzag_with_major_corners() -> tuple[list[tuple[float, float]], list[tuple[float, float]]]:
    """Tạo chuỗi > 40 điểm gồm các góc nhọn lớn xen kẽ các gợn nhỏ (> 25m)."""
    major_corners = [
        (10.8725, 106.8070),
        (10.8750, 106.7990),
        (10.8775, 106.8070),
    ]
    coords: list[tuple[float, float]] = [(10.8700, 106.8030)]
    anchors = [(10.8700, 106.8030), *major_corners, (10.8800, 106.8030)]
    for seg_idx in range(len(anchors) - 1):
        a_lat, a_lon = anchors[seg_idx]
        b_lat, b_lon = anchors[seg_idx + 1]
        for step in range(2, 11):
            frac = step / 12.0
            jitter = 0.00030 if step % 2 == 1 else -0.00030
            coords.append((a_lat + (b_lat - a_lat) * frac, a_lon + (b_lon - a_lon) * frac + jitter))
        coords.append(anchors[seg_idx + 1])
    return coords, major_corners


def test_simplify_douglas_peucker_default_30_and_preserves_corners():
    """Mặc định giữ tối đa 30 điểm và giữ các góc nhọn lớn khi tăng ngưỡng Douglas-Peucker."""
    coords, major_corners = _build_zigzag_with_major_corners()
    assert len(coords) > 35

    simplified = drawing_snap.simplify_douglas_peucker(coords)
    assert len(simplified) <= 30
    assert simplified[0] == coords[0]
    assert simplified[-1] == coords[-1]
    for corner in major_corners:
        assert corner in simplified

    # 25 điểm hình răng cưa rõ rệt -> mặc định 30 điểm phải giữ nhiều hơn ngưỡng cũ 18
    twenty_five = [
        (10.8700 + i * 0.0006, 106.8030 + (0.0006 if i % 2 else 0.0))
        for i in range(25)
    ]
    kept_default = drawing_snap.simplify_douglas_peucker(twenty_five)
    assert 19 <= len(kept_default) <= 30
