package io.legado.app.ui.welcome

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.runtime.Composable
import io.legado.app.base.BaseComposeActivity
import io.legado.app.feature.onboarding.OnboardingRouteScreen
import io.legado.app.ui.main.MainActivity

/**
 * 欢迎引导兼容宿主。Manifest 入口与 MainActivity 首启 Intent 依赖本类名，
 * 故保留 Activity；实际状态与行为在 feature/onboarding。
 */
class WelcomeActivity : BaseComposeActivity() {

    companion object {
        private const val NEXT = "io.legado.app.embedded.NEXT"

        fun createIntent(context: Context, destination: Intent): Intent =
            Intent(context, WelcomeActivity::class.java).apply {
                // 保留文档只读授权和目的页；引导结束不能把正文请求变成书架首页。
                clipData = destination.clipData
                addFlags(destination.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION)
                putExtra(NEXT, Intent(destination).setClass(context, MainActivity::class.java).setFlags(0))
            }
    }

    @Composable
    override fun Content() {
        OnboardingRouteScreen(
            onFinish = { finish() },
            onNavigateHome = {
                @Suppress("DEPRECATION")
                val next = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(NEXT, Intent::class.java)
                    else intent.getParcelableExtra<Intent>(NEXT)
                startActivity(next?.takeIf { it.component?.className == MainActivity::class.java.name }
                    ?: MainActivity.createHomeIntent(this@WelcomeActivity))
                finish()
            }
        )
    }
}
