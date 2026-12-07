package com.example.runtrack

import com.example.runtrack.network.model.auth.GoogleLoginRequest
import com.example.runtrack.network.model.auth.LoginResponse
import com.example.runtrack.network.model.user.UserResponse
import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class GoogleLoginTest {

    private val gson = Gson()

    @Test
    fun testGoogleLoginRequestPayload() {
        val request = GoogleLoginRequest(id_token = "mock_google_id_token_12345")
        val json = gson.toJson(request)

        assertEquals("""{"id_token":"mock_google_id_token_12345"}""", json)

        val parsedRequest = gson.fromJson(json, GoogleLoginRequest::class.java)
        assertEquals("mock_google_id_token_12345", parsedRequest.id_token)
    }

    @Test
    fun testGoogleLoginResponseParsingWithUser() {
        val json = """
            {
                "access_token": "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9...",
                "token_type": "bearer",
                "user": {
                    "id": 42,
                    "email": "runner.google@example.com",
                    "full_name": "Google Runner",
                    "avatar_url": "https://lh3.googleusercontent.com/avatar.jpg"
                }
            }
        """.trimIndent()

        val response = gson.fromJson(json, LoginResponse::class.java)

        assertEquals("eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9...", response.access_token)
        assertEquals("bearer", response.token_type)

        assertNotNull(response.user)
        val user = response.user!!
        assertEquals(42, user.id)
        assertEquals("runner.google@example.com", user.email)
        assertEquals("Google Runner", user.full_name)
        assertEquals("https://lh3.googleusercontent.com/avatar.jpg", user.avatar_url)
    }

    @Test
    fun testGoogleLoginResponseParsingWithoutUserFallback() {
        val json = """
            {
                "access_token": "token_only_123",
                "token_type": "bearer"
            }
        """.trimIndent()

        val response = gson.fromJson(json, LoginResponse::class.java)

        assertEquals("token_only_123", response.access_token)
        assertEquals("bearer", response.token_type)
        assertNull(response.user)
    }
}
