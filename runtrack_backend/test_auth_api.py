def test_register_login_and_duplicate_email(client):
    reg = client.post(
        "/auth/register",
        json={"email": "runner1@runtrack.vn", "password": "Password123", "full_name": "Runner One"},
    )
    assert reg.status_code == 200
    assert reg.json()["user"] == "runner1@runtrack.vn"

    dup = client.post(
        "/auth/register",
        json={"email": "runner1@runtrack.vn", "password": "Password123", "full_name": "Runner One"},
    )
    assert dup.status_code == 400

    bad_login = client.post(
        "/auth/login",
        json={"email": "runner1@runtrack.vn", "password": "WrongPassword"},
    )
    assert bad_login.status_code == 401

    login = client.post(
        "/auth/login",
        json={"email": "runner1@runtrack.vn", "password": "Password123"},
    )
    assert login.status_code == 200
    assert login.json()["token_type"] == "bearer"
    assert login.json()["access_token"]


def test_email_validation_422(client):
    res = client.post(
        "/auth/register",
        json={"email": "not-an-email", "password": "Password123", "full_name": "Bad Email"},
    )
    assert res.status_code == 422


def test_change_password_and_logout_blacklist(client):
    client.post(
        "/auth/register",
        json={"email": "sec@runtrack.vn", "password": "OldPassword1", "full_name": "Sec Runner"},
    )
    token = client.post(
        "/auth/login",
        json={"email": "sec@runtrack.vn", "password": "OldPassword1"},
    ).json()["access_token"]
    headers = {"Authorization": f"Bearer {token}"}

    wrong_change = client.put(
        "/auth/change-password",
        headers=headers,
        json={"old_password": "WrongOldPassword", "new_password": "NewPassword2"},
    )
    assert wrong_change.status_code == 400

    ok_change = client.put(
        "/auth/change-password",
        headers=headers,
        json={"old_password": "OldPassword1", "new_password": "NewPassword2"},
    )
    assert ok_change.status_code == 200

    relogin = client.post(
        "/auth/login",
        json={"email": "sec@runtrack.vn", "password": "NewPassword2"},
    )
    assert relogin.status_code == 200
    new_token = relogin.json()["access_token"]
    new_headers = {"Authorization": f"Bearer {new_token}"}

    # Trước khi logout, token hợp lệ truy cập được /user/profile
    assert client.get("/user/profile", headers=new_headers).status_code == 200

    # Logout đưa token vào blacklist (gọi lặp lại vẫn idempotent 200)
    assert client.post("/auth/logout", headers=new_headers).status_code == 200
    assert client.post("/auth/logout", headers=new_headers).status_code == 200

    # Sau khi logout, token cũ bị từ chối 401
    after_logout = client.get("/user/profile", headers=new_headers)
    assert after_logout.status_code == 401

    # Thiếu hoặc sai token trả 401
    assert client.get("/user/profile").status_code == 401
    assert client.get("/user/profile", headers={"Authorization": "Bearer invalid.jwt"}).status_code == 401


def test_google_login_new_user(client, monkeypatch):
    mock_payload = {
        "email": "newgoogleuser@example.com",
        "name": "Google Runner",
        "picture": "https://lh3.googleusercontent.com/avatar.jpg",
    }
    monkeypatch.setattr(
        "google.oauth2.id_token.verify_oauth2_token",
        lambda id_token, request, audience: mock_payload,
    )

    res = client.post("/auth/google", json={"id_token": "valid_google_token"})
    assert res.status_code == 200
    data = res.json()
    assert data["token_type"] == "bearer"
    assert "access_token" in data
    assert data["user"]["email"] == "newgoogleuser@example.com"
    assert data["user"]["full_name"] == "Google Runner"
    assert data["user"]["avatar_url"] == "https://lh3.googleusercontent.com/avatar.jpg"


def test_google_login_existing_user(client, monkeypatch):
    client.post(
        "/auth/register",
        json={"email": "existing_google@example.com", "password": "Password123", "full_name": "Existing User"},
    )

    mock_payload = {
        "email": "existing_google@example.com",
        "name": "Existing User",
    }
    monkeypatch.setattr(
        "google.oauth2.id_token.verify_oauth2_token",
        lambda id_token, request, audience: mock_payload,
    )

    res = client.post("/auth/google", json={"id_token": "valid_google_token_2"})
    assert res.status_code == 200
    data = res.json()
    assert data["token_type"] == "bearer"
    assert "access_token" in data
    assert data["user"]["email"] == "existing_google@example.com"
    assert data["user"]["full_name"] == "Existing User"


def test_google_login_invalid_token_401(client, monkeypatch):
    def mock_verify_raise(*args, **kwargs):
        raise ValueError("Invalid id_token signature")

    monkeypatch.setattr("google.oauth2.id_token.verify_oauth2_token", mock_verify_raise)

    res = client.post("/auth/google", json={"id_token": "invalid_token"})
    assert res.status_code == 401
    assert "detail" in res.json()


def test_openapi_has_http_bearer_and_login_response_schema(client):
    res = client.get("/openapi.json")
    assert res.status_code == 200
    spec = res.json()

    schemes = spec.get("components", {}).get("securitySchemes", {})
    assert "HTTPBearer" in schemes
    assert schemes["HTTPBearer"]["type"] == "http"
    assert schemes["HTTPBearer"]["scheme"] == "bearer"

    profile_op = spec["paths"]["/user/profile"]["get"]
    assert {"HTTPBearer": []} in profile_op.get("security", [])

    logout_op = spec["paths"]["/auth/logout"]["post"]
    assert {"HTTPBearer": []} in logout_op.get("security", [])

    login_schema_ref = (
        spec["paths"]["/auth/login"]["post"]["responses"]["200"]["content"]["application/json"]["schema"]["$ref"]
    )
    assert login_schema_ref.endswith("/AuthTokenResponse")

    auth_schema = spec["components"]["schemas"]["AuthTokenResponse"]
    assert {"access_token", "token_type", "user"}.issubset(set(auth_schema["properties"].keys()))

    assert client.post("/auth/logout").status_code == 401
