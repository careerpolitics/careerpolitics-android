package com.murari.careerpolitics.activities

import android.os.Bundle
import android.view.LayoutInflater
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.viewbinding.ViewBinding

abstract class BaseActivity<B : ViewBinding> : AppCompatActivity() {
    protected var binding: B? = null

    protected abstract fun inflateBinding(inflater: LayoutInflater): B

    override fun onCreate(savedInstanceState: Bundle?) {
        // Transparent system bars with icon colours following dark mode. Android 15+ (target 35+)
        // forces edge-to-edge anyway; this makes API 29–34 behave the same.
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = inflateBinding(layoutInflater).also { setContentView(it.root) }
    }

    override fun onDestroy() {
        super.onDestroy()
        binding = null
    }
}