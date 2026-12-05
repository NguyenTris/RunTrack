package com.example.runtrack.settings

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.example.runtrack.R
import com.example.runtrack.util.LocaleAndFontUtils

/**
 * [SCR-LANG-01] Language & Font Scaling Settings Screen.
 */
class LanguageFragment : Fragment() {

    private lateinit var cardVi: View
    private lateinit var radioVi: TextView
    private lateinit var cardEn: View
    private lateinit var radioEn: TextView

    private lateinit var cardScaleSmall: View
    private lateinit var radioScaleSmall: TextView
    private lateinit var cardScaleStd: View
    private lateinit var radioScaleStd: TextView
    private lateinit var cardScaleLarge: View
    private lateinit var radioScaleLarge: TextView
    private lateinit var cardScaleXlarge: View
    private lateinit var radioScaleXlarge: TextView

    private var currentLanguage = AppLanguage.VIETNAMESE
    private var currentScale = HudFontScale.STANDARD

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.fragment_hud_language, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        initViews(view)
        loadPreferences()
        setupListeners(view)
        updateRadioUI()
    }

    private fun initViews(view: View) {
        cardVi = view.findViewById(R.id.card_lang_vi)
        radioVi = view.findViewById(R.id.radio_vi_indicator)
        cardEn = view.findViewById(R.id.card_lang_en)
        radioEn = view.findViewById(R.id.radio_en_indicator)

        cardScaleSmall = view.findViewById(R.id.card_scale_small)
        radioScaleSmall = view.findViewById(R.id.radio_scale_small_indicator)
        cardScaleStd = view.findViewById(R.id.card_scale_std)
        radioScaleStd = view.findViewById(R.id.radio_scale_std_indicator)
        cardScaleLarge = view.findViewById(R.id.card_scale_large)
        radioScaleLarge = view.findViewById(R.id.radio_scale_large_indicator)
        cardScaleXlarge = view.findViewById(R.id.card_scale_xlarge)
        radioScaleXlarge = view.findViewById(R.id.radio_scale_xlarge_indicator)
    }

    private fun loadPreferences() {
        val context = requireContext()
        currentLanguage = LocaleAndFontUtils.getSavedLanguage(context)
        currentScale = LocaleAndFontUtils.getSavedFontScale(context)
    }

    private fun setupListeners(view: View) {
        view.findViewById<View>(R.id.btnBack)?.setOnClickListener {
            parentFragmentManager.popBackStack()
        }

        cardVi.setOnClickListener {
            if (currentLanguage != AppLanguage.VIETNAMESE) {
                currentLanguage = AppLanguage.VIETNAMESE
                LocaleAndFontUtils.saveLanguage(requireContext(), AppLanguage.VIETNAMESE)
                updateRadioUI()
                requireActivity().recreate()
            }
        }
        cardEn.setOnClickListener {
            if (currentLanguage != AppLanguage.ENGLISH) {
                currentLanguage = AppLanguage.ENGLISH
                LocaleAndFontUtils.saveLanguage(requireContext(), AppLanguage.ENGLISH)
                updateRadioUI()
                requireActivity().recreate()
            }
        }

        cardScaleSmall.setOnClickListener {
            if (currentScale != HudFontScale.SMALL) {
                currentScale = HudFontScale.SMALL
                LocaleAndFontUtils.saveFontScale(requireContext(), HudFontScale.SMALL)
                updateRadioUI()
                requireActivity().recreate()
            }
        }
        cardScaleStd.setOnClickListener {
            if (currentScale != HudFontScale.STANDARD) {
                currentScale = HudFontScale.STANDARD
                LocaleAndFontUtils.saveFontScale(requireContext(), HudFontScale.STANDARD)
                updateRadioUI()
                requireActivity().recreate()
            }
        }
        cardScaleLarge.setOnClickListener {
            if (currentScale != HudFontScale.LARGE) {
                currentScale = HudFontScale.LARGE
                LocaleAndFontUtils.saveFontScale(requireContext(), HudFontScale.LARGE)
                updateRadioUI()
                requireActivity().recreate()
            }
        }
        cardScaleXlarge.setOnClickListener {
            if (currentScale != HudFontScale.EXTRA_LARGE) {
                currentScale = HudFontScale.EXTRA_LARGE
                LocaleAndFontUtils.saveFontScale(requireContext(), HudFontScale.EXTRA_LARGE)
                updateRadioUI()
                requireActivity().recreate()
            }
        }
    }

    private fun updateRadioUI() {
        val context = context ?: return
        val activeColor = ContextCompat.getColor(context, R.color.kinetic_orange)
        val dimColor = ContextCompat.getColor(context, R.color.hud_text_dim)

        radioVi.text = if (currentLanguage == AppLanguage.VIETNAMESE) "●" else "○"
        radioVi.setTextColor(if (currentLanguage == AppLanguage.VIETNAMESE) activeColor else dimColor)

        radioEn.text = if (currentLanguage == AppLanguage.ENGLISH) "●" else "○"
        radioEn.setTextColor(if (currentLanguage == AppLanguage.ENGLISH) activeColor else dimColor)

        radioScaleSmall.text = if (currentScale == HudFontScale.SMALL) "●" else "○"
        radioScaleSmall.setTextColor(if (currentScale == HudFontScale.SMALL) activeColor else dimColor)

        radioScaleStd.text = if (currentScale == HudFontScale.STANDARD) "●" else "○"
        radioScaleStd.setTextColor(if (currentScale == HudFontScale.STANDARD) activeColor else dimColor)

        radioScaleLarge.text = if (currentScale == HudFontScale.LARGE) "●" else "○"
        radioScaleLarge.setTextColor(if (currentScale == HudFontScale.LARGE) activeColor else dimColor)

        radioScaleXlarge.text = if (currentScale == HudFontScale.EXTRA_LARGE) "●" else "○"
        radioScaleXlarge.setTextColor(if (currentScale == HudFontScale.EXTRA_LARGE) activeColor else dimColor)
    }
}
