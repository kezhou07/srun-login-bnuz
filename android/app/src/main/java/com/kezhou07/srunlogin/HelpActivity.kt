package com.kezhou07.srunlogin

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.ImageButton

class HelpActivity : Activity() {

    companion object {
        fun start(context: Context) {
            context.startActivity(Intent(context, HelpActivity::class.java))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_help)
        findViewById<ImageButton>(R.id.helpBackButton).setOnClickListener {
            finish()
        }
    }
}
