package com.example.runtrack

import android.content.Context
import androidx.appcompat.app.AppCompatActivity
import com.example.runtrack.util.LocaleAndFontUtils

abstract class BaseActivity : AppCompatActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleAndFontUtils.applyContext(newBase))
    }
}
