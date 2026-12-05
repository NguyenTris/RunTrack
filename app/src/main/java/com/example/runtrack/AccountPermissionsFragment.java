package com.example.runtrack;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.SwitchCompat;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.example.runtrack.settings.ActivityPrivacyFragment;
import com.example.runtrack.settings.FriendRequestsFragment;
import com.example.runtrack.settings.LoggedInDevicesFragment;

/**
 * [SCR-08] Account Security & Background System Permissions Fragment.
 */
public class AccountPermissionsFragment extends Fragment {

    private static final String PREFS_SECURITY = "runtrack_security";
    private SwitchCompat switch2Fa;
    private TextView tagBgLoc;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_hud_account_permissions, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        initViews(view);
        loadPreferences();
        checkPermissionsState();
        setupListeners(view);
    }

    private void initViews(@NonNull View view) {
        switch2Fa = view.findViewById(R.id.switch2Fa);
        tagBgLoc = view.findViewById(R.id.tagBgLoc);
    }

    private void loadPreferences() {
        if (getContext() == null || switch2Fa == null) return;
        SharedPreferences prefs = requireContext().getSharedPreferences(PREFS_SECURITY, Context.MODE_PRIVATE);
        switch2Fa.setChecked(prefs.getBoolean("two_factor_auth", true));
    }

    private void checkPermissionsState() {
        if (getContext() == null || tagBgLoc == null) return;
        boolean hasFineLoc = ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        if (hasFineLoc) {
            tagBgLoc.setText("GRANTED");
            tagBgLoc.setBackgroundResource(R.drawable.hud_badge_green);
        } else {
            tagBgLoc.setText("PROMPT");
            tagBgLoc.setBackgroundResource(R.drawable.hud_badge_cyan);
        }
    }

    private void setupListeners(@NonNull View view) {
        // Header Back (< HUB)
        View btnBack = view.findViewById(R.id.btnBack);
        if (btnBack != null) {
            btnBack.setOnClickListener(v -> getParentFragmentManager().popBackStack());
        }

        if (switch2Fa != null) {
            switch2Fa.setOnCheckedChangeListener((buttonView, isChecked) -> {
                if (getContext() == null) return;
                SharedPreferences prefs = requireContext().getSharedPreferences(PREFS_SECURITY, Context.MODE_PRIVATE);
                prefs.edit().putBoolean("two_factor_auth", isChecked).apply();
                Toast.makeText(requireContext(), isChecked ? "Đã bật xác thực 2 lớp TOTP" : "Đã tắt xác thực 2 lớp", Toast.LENGTH_SHORT).show();
            });
        }

        // Change Password Button
        View btnChangePassword = view.findViewById(R.id.btnChangePassword);
        if (btnChangePassword != null) {
            btnChangePassword.setOnClickListener(v -> {
                if (requireActivity() instanceof HudSettingsActivity) {
                    ((HudSettingsActivity) requireActivity()).navigateToFragment(new ChangePasswordFragment(), "CHANGE_PASSWORD");
                }
            });
        }

        // Logged-in Devices Button
        View btnActiveDevices = view.findViewById(R.id.btnActiveDevices);
        if (btnActiveDevices != null) {
            btnActiveDevices.setOnClickListener(v -> {
                if (requireActivity() instanceof HudSettingsActivity) {
                    ((HudSettingsActivity) requireActivity()).navigateToFragment(new LoggedInDevicesFragment(), "LOGGED_IN_DEVICES");
                }
            });
        }

        // Activity Privacy Button
        View btnActivityPrivacy = view.findViewById(R.id.btnActivityPrivacy);
        if (btnActivityPrivacy != null) {
            btnActivityPrivacy.setOnClickListener(v -> {
                if (requireActivity() instanceof HudSettingsActivity) {
                    ((HudSettingsActivity) requireActivity()).navigateToFragment(new ActivityPrivacyFragment(), "ACTIVITY_PRIVACY");
                }
            });
        }

        // Friend Requests Button
        View btnFriendRequests = view.findViewById(R.id.btnFriendRequests);
        if (btnFriendRequests != null) {
            btnFriendRequests.setOnClickListener(v -> {
                if (requireActivity() instanceof HudSettingsActivity) {
                    ((HudSettingsActivity) requireActivity()).navigateToFragment(new FriendRequestsFragment(), "FRIEND_REQUESTS");
                }
            });
        }

        // Revoke JWT / Logout Button
        View btnRevokeJwt = view.findViewById(R.id.btnRevokeJwt);
        if (btnRevokeJwt != null) {
            btnRevokeJwt.setOnClickListener(v -> {
                SessionManager.setLoggedIn(requireContext(), false);
                Intent intent = new Intent(requireContext(), LoginActivity.class);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                startActivity(intent);
                requireActivity().finish();
            });
        }
    }
}
