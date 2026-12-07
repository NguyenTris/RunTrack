from models import GpsArtRouteDB


def test_get_gps_art_routes_without_lat_lon_seeds_and_returns_points(client, db_session):
    """Kiểm tra GET /gps-art/routes không truyền lat/lon sẽ tự động seed DB và trả về mảng points."""
    # Xóa sạch bảng gps_art_routes để kiểm tra tính năng auto-seed
    db_session.query(GpsArtRouteDB).delete()
    db_session.commit()

    res = client.get("/gps-art/routes")
    assert res.status_code == 200
    routes = res.json()
    assert len(routes) == 4

    for route in routes:
        assert "id" in route
        assert "name" in route
        assert "distance_km" in route
        assert "city" in route
        assert "icon_key" in route
        assert "points" in route
        assert isinstance(route["points"], list)
        assert len(route["points"]) > 0
        for pt in route["points"]:
            assert "lat" in pt and isinstance(pt["lat"], float)
            assert "lng" in pt and isinstance(pt["lng"], float)


def test_get_gps_art_routes_city_flexible_filter(client, db_session):
    """Kiểm tra so khớp linh hoạt tên thành phố (Hồ Chí Minh vs TP.HCM, Hà Nội vs Ha Noi)."""
    # Lấy tuyến TP.HCM với từ khóa "Hồ Chí Minh"
    res_hcm = client.get("/gps-art/routes?city=Hồ Chí Minh")
    assert res_hcm.status_code == 200
    routes_hcm = res_hcm.json()
    assert len(routes_hcm) == 2
    assert all("TP.HCM" in r["city"] or "Hồ Chí Minh" in r["city"] for r in routes_hcm)

    # Lấy tuyến TP.HCM với từ khóa "Sài Gòn"
    res_sg = client.get("/gps-art/routes?city=Sài Gòn")
    assert res_sg.status_code == 200
    routes_sg = res_sg.json()
    assert len(routes_sg) == 2

    # Lấy tuyến Hà Nội với từ khóa "Ha Noi"
    res_hn = client.get("/gps-art/routes?city=Ha Noi")
    assert res_hn.status_code == 200
    routes_hn = res_hn.json()
    assert len(routes_hn) == 2
    assert all("Hà Nội" in r["city"] for r in routes_hn)


def test_get_gps_art_routes_city_fallback_when_not_matched(client, db_session):
    """Kiểm tra fallback trả về toàn bộ tuyến khi không khớp tên thành phố bất kỳ."""
    res = client.get("/gps-art/routes?city=Thanh Hóa")
    assert res.status_code == 200
    routes = res.json()
    # Phải fallback trả về toàn bộ tuyến (4) thay vì trả về mảng rỗng []
    assert len(routes) == 4


def test_get_gps_art_routes_with_lat_lon(client):
    """Kiểm tra truyền đủ lat & lon gọi nhánh sinh đường thực tế."""
    res = client.get("/gps-art/routes?lat=21.0285&lon=105.8542&city=Hà Nội")
    assert res.status_code == 200
    routes = res.json()
    assert len(routes) > 0
    assert "points" in routes[0]
