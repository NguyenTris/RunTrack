package com.example.runtrack;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.SwitchCompat;
import androidx.fragment.app.Fragment;

import com.example.runtrack.settings.GpsAccuracyFragment;
import com.example.runtrack.settings.MapStyleFragment;
import com.example.runtrack.settings.UnitsFragment;

/**
 * [SCR-02] Run Preferences & Audio Cues Fragment.
 */
public class RunPreferencesFragment extends Fragment {

    private static final String PREFS_NAME = "runtrack_run_preferences";

    private SwitchCompat switchAudioCues;
    private SwitchCompat switchAutoPause;
    private SwitchCompat switchHighContrastMap;

    private Button btnInterval500m;
    private Button btnInterval1km;
    private Button btnInterval2km;

    private Button btnUnitMetric;
    private Button btnUnitImperial;

    private String selectedInterval = "1.0KM";
    private String selectedUnitSystem = "METRIC";

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_hud_run_preferences, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        initViews(view);
        loadPreferences();
        setupListeners(view);
    }

    private void initViews(@NonNull View view) {
        switchAudioCues = view.findViewById(R.id.switchAudioCues);
        switchAutoPause = view.findViewById(R.id.switchAutoPause);
        switchHighContrastMap = view.findViewById(R.id.switchHighContrastMap);

        btnInterval500m = view.findViewById(R.id.btnInterval500m);
        btnInterval1km = view.findViewById(R.id.btnInterval1km);
        btnInterval2km = view.findViewById(R.id.btnInterval2km);

        btnUnitMetric = view.findViewById(R.id.btnUnitMetric);
        btnUnitImperial = view.findViewById(R.id.btnUnitImperial);
    }

    private void loadPreferences() {
        if (getContext() == null) return;
        SharedPreferences prefs = requireContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);

        if (switchAudioCues != null) {
            switchAudioCues.setChecked(prefs.getBoolean("audio_cues_enabled", true));
        }
        if (switchAutoPause != null) {
            switchAutoPause.setChecked(prefs.getBoolean("auto_pause_enabled", true));
        }
        if (switchHighContrastMap != null) {
            switchHighContrastMap.setChecked(prefs.getBoolean("high_contrast_map", true));
        }

        selectedInterval = prefs.getString("audio_cues_interval", "1.0KM");
        updateIntervalButtonsUI();

        selectedUnitSystem = prefs.getString("unit_system", "METRIC");
        updateUnitButtonsUI();
    }

    private void setupListeners(@NonNull View view) {
        View btnBack = view.findViewById(R.id.btnBack);
        if (btnBack != null) {
            btnBack.setOnClickListener(v -> getParentFragmentManager().popBackStack());
        }

        View btnGpsAccuracy = view.findViewById(R.id.btnGpsAccuracy);
        if (btnGpsAccuracy != null) {
            btnGpsAccuracy.setOnClickListener(v -> {
                if (requireActivity() instanceof HudSettingsActivity) {
                    ((HudSettingsActivity) requireActivity()).navigateToFragment(new GpsAccuracyFragment(), "GPS_ACCURACY");
                }
            });
        }

        View btnMapStyle = view.findViewById(R.id.btnMapStyle);
        if (btnMapStyle != null) {
            btnMapStyle.setOnClickListener(v -> {
                if (requireActivity() instanceof HudSettingsActivity) {
                    ((HudSettingsActivity) requireActivity()).navigateToFragment(new MapStyleFragment(), "MAP_STYLE");
                }
            });
        }

        View btnUnitsSettings = view.findViewById(R.id.btnUnitsSettings);
        if (btnUnitsSettings != null) {
            btnUnitsSettings.setOnClickListener(v -> {
                if (requireActivity() instanceof HudSettingsActivity) {
                    ((HudSettingsActivity) requireActivity()).navigateToFragment(new UnitsFragment(), "UNITS_SETTINGS");
                }
            });
        }

        if (btnInterval500m != null) {
            btnInterval500m.setOnClickListener(v -> {
                selectedInterval = "500M";
                updateIntervalButtonsUI();
            });
        }
        if (btnInterval1km != null) {
            btnInterval1km.setOnClickListener(v -> {
                selectedInterval = "1.0KM";
                updateIntervalButtonsUI();
            });
        }
        if (btnInterval2km != null) {
            btnInterval2km.setOnClickListener(v -> {
                selectedInterval = "2.0KM";
                updateIntervalButtonsUI();
            });
        }

        if (btnUnitMetric != null) {
            btnUnitMetric.setOnClickListener(v -> {
                selectedUnitSystem = "METRIC";
                updateUnitButtonsUI();
            });
        }
        if (btnUnitImperial != null) {
            btnUnitImperial.setOnClickListener(v -> {
                selectedUnitSystem = "IMPERIAL";
                updateUnitButtonsUI();
            });
        }

        View btnSave = view.findViewById(R.id.btnSavePreferences);
        if (btnSave != null) {
            btnSave.setOnClickListener(v -> savePreferences());
        }
    }

    private void updateIntervalButtonsUI() {
        if (btnInterval500m == null || btnInterval1km == null || btnInterval2km == null) return;
        boolean is500 = "500M".equals(selectedInterval);
        boolean is1k = "1.0KM".equals(selectedInterval);
        boolean is2k = "2.0KM".equals(selectedInterval);

        btnInterval500m.setAlpha(is500 ? 1.0f : 0.6f);
        btnInterval1km.setAlpha(is1k ? 1.0f : 0.6f);
        btnInterval2km.setAlpha(is2k ? 1.0f : 0.6f);
    }

    private void updateUnitButtonsUI() {
        if (btnUnitMetric == null || btnUnitImperial == null) return;
        boolean isMetric = "METRIC".equals(selectedUnitSystem);

        btnUnitMetric.setAlpha(isMetric ? 1.0f : 0.6f);
        btnUnitImperial.setAlpha(!isMetric ? 1.0f : 0.6f);
    }

    private void savePreferences() {
        if (getContext() == null) return;
        SharedPreferences prefs = requireContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);

        prefs.edit()
                .putBoolean("audio_cues_enabled", switchAudioCues != null && switchAudioCues.isChecked())
                .putBoolean("auto_pause_enabled", switchAutoPause != null && switchAutoPause.isChecked())
                .putBoolean("high_contrast_map", switchHighContrastMap != null && switchHighContrastMap.isChecked())
                .putString("audio_cues_interval", selectedInterval)
                .putString("unit_system", selectedUnitSystem)
                .apply();

        Toast.makeText(requireContext(), "Đã lưu toàn bộ tùy chọn chạy & giọng nói!", Toast.LENGTH_SHORT).show();
        getParentFragmentManager().popBackStack();
    }
}
