package com.example.runtrack

import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.util.Log
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.example.runtrack.databinding.ActivityLoginBinding
import com.example.runtrack.network.ApiClient
import com.example.runtrack.network.model.auth.GoogleLoginRequest
import com.example.runtrack.network.model.auth.LoginRequest
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class LoginActivity : BaseActivity() {

    private lateinit var binding: ActivityLoginBinding
    private var isPasswordVisible = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        binding = ActivityLoginBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val root = binding.root
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        setupListeners()
    }

    private fun setupListeners() {
        // Toggle password visibility
        binding.tvTogglePassword.setOnClickListener {
            togglePasswordVisibility()
        }

        // Login Button click listener
        binding.btnLogin.setOnClickListener {
            performLogin()
        }

        // Google Sign-In Button click listener
        binding.btnSocialLogin.setOnClickListener {
            performGoogleSignIn()
        }

        // Forgot Password OTP flow
        binding.tvForgotPassword.setOnClickListener {
            val prefillEmail = binding.etEmail.text?.toString()?.trim().orEmpty()
            ForgotPasswordDialogHelper.show(this, lifecycleScope, prefillEmail)
        }

        // Navigate to Register Activity
        binding.tvRegister.setOnClickListener {
            val intent = Intent(this, RegisterActivity::class.java)
            startActivity(intent)
        }
    }

    private fun togglePasswordVisibility() {
        if (isPasswordVisible) {
            binding.etPassword.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            binding.tvTogglePassword.setText(R.string.toggle_show_pass)
            isPasswordVisible = false
        } else {
            binding.etPassword.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            binding.tvTogglePassword.setText(R.string.toggle_hide_pass)
            isPasswordVisible = true
        }
        binding.etPassword.setSelection(binding.etPassword.text?.length ?: 0)
    }

    private fun performLogin() {
        val email = binding.etEmail.text?.toString()?.trim().orEmpty()
        val password = binding.etPassword.text?.toString()?.trim().orEmpty()

        if (email.isEmpty()) {
            binding.etEmail.error = "Vui lòng nhập email"
            binding.etEmail.requestFocus()
            return
        }

        if (password.isEmpty()) {
            binding.etPassword.error = "Vui lòng nhập mật khẩu"
            binding.etPassword.requestFocus()
            return
        }

        // Disable button during network call to prevent double submissions
        binding.btnLogin.isEnabled = false
        Toast.makeText(this, "Đang kết nối tới VPS...", Toast.LENGTH_SHORT).show()

        lifecycleScope.launch {
            try {
                val request = LoginRequest(email = email, password = password)
                val response = withContext(Dispatchers.IO) {
                    ApiClient.instance.login(request)
                }

                binding.btnLogin.isEnabled = true

                if (response.isSuccessful && response.body() != null) {
                    val loginResponse = response.body()!!
                    val token = loginResponse.access_token

                    Log.d("LoginActivity", "Đăng nhập thành công! Token: $token")
                    Toast.makeText(this@LoginActivity, "Đăng nhập thành công", Toast.LENGTH_SHORT).show()

                    // Save session & navigate
                    SessionManager.setLoggedIn(this@LoginActivity, true)
                    SessionManager.setUsername(this@LoginActivity, email)
                    SessionManager.saveAuthToken(this@LoginActivity, token)

                    if (loginResponse.user != null) {
                        val user = loginResponse.user
                        SessionManager.saveUserId(this@LoginActivity, user.id)
                        val name = if (!user.full_name.isNullOrBlank()) user.full_name else user.email.substringBefore("@")
                        SessionManager.saveFullName(this@LoginActivity, name)
                        if (!user.avatar_url.isNullOrBlank()) {
                            SessionManager.saveAvatarUrl(this@LoginActivity, user.avatar_url)
                        }
                    } else {
                        try {
                            val userRes = ApiClient.getAuthenticatedService(this@LoginActivity).getCurrentUser()
                            if (userRes.isSuccessful && userRes.body() != null) {
                                val user = userRes.body()!!
                                SessionManager.saveUserId(this@LoginActivity, user.id)
                                val name = if (!user.full_name.isNullOrBlank()) user.full_name else user.email.substringBefore("@")
                                SessionManager.saveFullName(this@LoginActivity, name)
                                if (!user.avatar_url.isNullOrBlank()) {
                                    SessionManager.saveAvatarUrl(this@LoginActivity, user.avatar_url)
                                }
                            }
                        } catch (e: Exception) {
                            Log.w("LoginActivity", "Không thể đồng bộ thông tin user ngay: ${e.message}")
                        }
                    }

                    val intent = Intent(this@LoginActivity, AuthSuccessActivity::class.java)
                    startActivity(intent)
                    finish()
                } else {
                    val errorMsg = response.errorBody()?.string() ?: "Sai thông tin đăng nhập hoặc lỗi server"
                    Log.e("LoginActivity", "Đăng nhập thất bại: $errorMsg")
                    Toast.makeText(this@LoginActivity, "Đăng nhập thất bại: $errorMsg", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                binding.btnLogin.isEnabled = true
                Log.e("LoginActivity", "Lỗi kết nối mạng: ${e.message}", e)
                Toast.makeText(this@LoginActivity, "Lỗi kết nối VPS: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun performGoogleSignIn() {
        binding.btnSocialLogin.isEnabled = false
        binding.btnLogin.isEnabled = false

        val credentialManager = CredentialManager.create(this)
        val googleIdOption = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(false)
            .setServerClientId(getString(R.string.default_web_client_id))
            .setAutoSelectEnabled(false)
            .build()

        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()

        lifecycleScope.launch {
            try {
                val result = credentialManager.getCredential(this@LoginActivity, request)
                val credential = result.credential
                val googleIdTokenCredential = GoogleIdTokenCredential.createFrom(credential.data)
                val idToken = googleIdTokenCredential.idToken
                performGoogleLogin(idToken)
            } catch (e: GetCredentialCancellationException) {
                binding.btnSocialLogin.isEnabled = true
                binding.btnLogin.isEnabled = true
                Log.d("LoginActivity", "Người dùng đã hủy chọn tài khoản Google")
            } catch (e: GetCredentialException) {
                binding.btnSocialLogin.isEnabled = true
                binding.btnLogin.isEnabled = true
                Log.e("LoginActivity", "Lỗi Google Sign-In CredentialManager: ${e.message}", e)
                Toast.makeText(
                    this@LoginActivity,
                    "Không thể đăng nhập bằng Google: ${e.localizedMessage ?: "Lỗi xác thực"}",
                    Toast.LENGTH_LONG
                ).show()
            } catch (e: Exception) {
                binding.btnSocialLogin.isEnabled = true
                binding.btnLogin.isEnabled = true
                Log.e("LoginActivity", "Lỗi đăng nhập Google: ${e.message}", e)
                Toast.makeText(
                    this@LoginActivity,
                    "Lỗi đăng nhập Google: ${e.localizedMessage ?: "Lỗi hệ thống"}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun performGoogleLogin(idToken: String) {
        Toast.makeText(this, "Đang đăng nhập bằng Google...", Toast.LENGTH_SHORT).show()

        lifecycleScope.launch {
            try {
                val request = GoogleLoginRequest(id_token = idToken)
                val response = withContext(Dispatchers.IO) {
                    ApiClient.instance.googleLogin(request)
                }

                binding.btnSocialLogin.isEnabled = true
                binding.btnLogin.isEnabled = true

                if (response.isSuccessful && response.body() != null) {
                    val loginResponse = response.body()!!
                    val token = loginResponse.access_token

                    Log.d("LoginActivity", "Đăng nhập Google thành công! Token: $token")
                    Toast.makeText(this@LoginActivity, "Đăng nhập Google thành công", Toast.LENGTH_SHORT).show()

                    val userObj = loginResponse.user
                    val email = userObj?.email ?: ""
                    SessionManager.setLoggedIn(this@LoginActivity, true)
                    if (email.isNotEmpty()) {
                        SessionManager.setUsername(this@LoginActivity, email)
                    }
                    SessionManager.saveAuthToken(this@LoginActivity, token)

                    if (userObj != null) {
                        SessionManager.saveUserId(this@LoginActivity, userObj.id)
                        val name = if (!userObj.full_name.isNullOrBlank()) userObj.full_name else email.substringBefore("@")
                        SessionManager.saveFullName(this@LoginActivity, name)
                        if (!userObj.avatar_url.isNullOrBlank()) {
                            SessionManager.saveAvatarUrl(this@LoginActivity, userObj.avatar_url)
                        }
                    } else {
                        try {
                            val userRes = ApiClient.getAuthenticatedService(this@LoginActivity).getCurrentUser()
                            if (userRes.isSuccessful && userRes.body() != null) {
                                val user = userRes.body()!!
                                SessionManager.saveUserId(this@LoginActivity, user.id)
                                SessionManager.setUsername(this@LoginActivity, user.email)
                                val name = if (!user.full_name.isNullOrBlank()) user.full_name else user.email.substringBefore("@")
                                SessionManager.saveFullName(this@LoginActivity, name)
                                if (!user.avatar_url.isNullOrBlank()) {
                                    SessionManager.saveAvatarUrl(this@LoginActivity, user.avatar_url)
                                }
                            }
                        } catch (e: Exception) {
                            Log.w("LoginActivity", "Không thể đồng bộ thông tin user ngay: ${e.message}")
                        }
                    }

                    val intent = Intent(this@LoginActivity, AuthSuccessActivity::class.java)
                    startActivity(intent)
                    finish()
                } else {
                    val errorMsg = response.errorBody()?.string() ?: "Xác thực Google thất bại"
                    Log.e("LoginActivity", "Đăng nhập Google thất bại: $errorMsg")
                    Toast.makeText(this@LoginActivity, "Đăng nhập Google thất bại: $errorMsg", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                binding.btnSocialLogin.isEnabled = true
                binding.btnLogin.isEnabled = true
                Log.e("LoginActivity", "Lỗi kết nối mạng: ${e.message}", e)
                Toast.makeText(this@LoginActivity, "Lỗi kết nối server: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
            }
        }
    }
}
