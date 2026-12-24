package com.manomaestra.studio

import android.app.Application
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat
import com.manomaestra.studio.data.CustomHands
import com.manomaestra.studio.engine.SceneRenderer

class StudioApp : Application() {
    override fun onCreate() {
        super.onCreate()
        SceneRenderer.typeface =
            runCatching { ResourcesCompat.getFont(this, R.font.poppins_bold) }.getOrNull() ?: Typeface.DEFAULT_BOLD
        CustomHands.init(this)
    }
}
