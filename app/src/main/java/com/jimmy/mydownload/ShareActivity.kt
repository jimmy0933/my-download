package com.jimmy.mydownload

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast

/**
 * Receives links shared from other apps and hands them to the screen that is already open,
 * instead of opening a second one inside the other app. Shows nothing itself.
 */
class ShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null && intent?.action == Intent.ACTION_SEND) {
            val link = BrowserAddress.sharedUrl(intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty())
            if (link == null) Toast.makeText(applicationContext, "分享的內容裡沒有網址", Toast.LENGTH_LONG).show()
            else startActivity(MainActivity.linkIntent(this, link))
        }
        finish()
    }
}
