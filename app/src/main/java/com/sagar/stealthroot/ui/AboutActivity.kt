package com.sagar.stealthroot.ui

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.sagar.stealthroot.databinding.ActivityAboutBinding

class AboutActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val binding = ActivityAboutBinding.inflate(layoutInflater)
        setContentView(binding.root)
    }
}
