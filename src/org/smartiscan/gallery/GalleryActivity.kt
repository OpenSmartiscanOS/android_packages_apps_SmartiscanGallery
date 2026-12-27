package org.smartiscan.gallery

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.widget.TextView

/** Stage-1 shell. Feature pages are implemented in later P4.4 stages. */
class GalleryActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val title = when (intent?.action) {
            MediaStore.ACTION_PICK, IntentActions.GET_CONTENT -> "选择照片"
            IntentActions.CROP -> "裁剪图片"
            else -> "相册"
        }
        setContentView(TextView(this).apply { text = title; textSize = 24f; gravity = Gravity.CENTER })
    }
}

private object IntentActions {
    const val GET_CONTENT = "android.intent.action.GET_CONTENT"
    const val CROP = "com.android.camera.action.CROP"
}
