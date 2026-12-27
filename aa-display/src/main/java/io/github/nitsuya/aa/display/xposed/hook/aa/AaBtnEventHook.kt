package io.github.nitsuya.aa.display.xposed.hook.aa

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.view.KeyEvent
import androidx.core.content.IntentCompat
import com.github.kyuubiran.ezxhelper.utils.findAllMethods
import com.github.kyuubiran.ezxhelper.utils.findMethod
import com.github.kyuubiran.ezxhelper.utils.hookBefore
import de.robv.android.xposed.callbacks.XC_LoadPackage
import io.github.nitsuya.aa.display.BuildConfig
import io.github.nitsuya.aa.display.util.AABroadcastConst
import io.github.nitsuya.aa.display.util.AADisplayConfig
import io.github.nitsuya.aa.display.xposed.hook.AaHook
import io.github.nitsuya.aa.display.xposed.hook.abortMethod
import io.github.nitsuya.aa.display.xposed.log
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

/** AA owns transport, volume and headset keys even when our car activity is visible. */
object AaBtnEventHook : AaHook() {
    override val tagName = "AAD_AaBtnEventHook"
    override fun isSupportProcess(processName: String) = processName == processProjection

    override fun hook(config: SharedPreferences?, lpparam: XC_LoadPackage.LoadPackageParam) {
        if (AADisplayConfig.VoiceAssistShell.get(config).isNullOrBlank()) return
        val projected = "android.intent.action.projected.KEY_EVENT"
        val installed = ConcurrentHashMap.newKeySet<Method>()
        findAllMethods(ContextWrapper::class.java) {
            name == "registerReceiver"
        }.hookBefore register@{ registration ->
            val receiver = registration.args.getOrNull(0) ?: return@register
            val filter = registration.args.getOrNull(1) as? IntentFilter ?: return@register
            if (!filter.hasAction(projected) && !filter.hasAction(Intent.ACTION_MEDIA_BUTTON)) return@register
            runCatching {
                val receive = findMethod(receiver.javaClass, findSuper = true) {
                    name == "onReceive" && parameterTypes.contentEquals(
                        arrayOf(Context::class.java, Intent::class.java)
                    )
                }
                if (!installed.add(receive)) return@register
                receive.hookBefore event@{ call ->
                    val intent = call.args[1] as? Intent ?: return@event
                    if (intent.action != projected && intent.action != Intent.ACTION_MEDIA_BUTTON) return@event
                    val key = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_KEY_EVENT,
                        KeyEvent::class.java) ?: return@event
                    if (key.keyCode != KeyEvent.KEYCODE_SEARCH) return@event
                    if (key.action == KeyEvent.ACTION_UP && !key.isCanceled) {
                        (call.args[0] as Context).sendBroadcast(Intent(AABroadcastConst.ACTION_SCREEN_CONTROL)
                            .setPackage(BuildConfig.APPLICATION_ID)
                            .putExtra(AABroadcastConst.EXTRA_ACTION, KeyEvent.KEYCODE_SEARCH))
                    }
                    call.abortMethod()
                }
            }.onFailure { log(tagName, "Cannot install custom search shortcut", it) }
        }
    }
}
