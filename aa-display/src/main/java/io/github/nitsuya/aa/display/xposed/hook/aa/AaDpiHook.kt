package io.github.nitsuya.aa.display.xposed.hook.aa

import android.content.SharedPreferences
import android.graphics.Point
import android.graphics.Rect
import io.github.nitsuya.aa.display.display.DisplayParamsPolicy
import com.github.kyuubiran.ezxhelper.utils.hookAfter
import com.github.kyuubiran.ezxhelper.utils.hookBefore
import com.github.kyuubiran.ezxhelper.utils.loadClass
import de.robv.android.xposed.callbacks.XC_LoadPackage
import io.github.nitsuya.aa.display.util.AADisplayConfig
import io.github.nitsuya.aa.display.xposed.hook.AaHook
import io.github.nitsuya.aa.display.xposed.log
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.enums.StringMatchType
import java.lang.reflect.Constructor

object AaDpiHook : AaHook() {
    override val tagName: String = "AAD_AaDpiHook"

    private lateinit var displayParamsConstructor: Constructor<*>
    private lateinit var carDisplayConstructor: Constructor<*>

    override fun isSupportProcess(processName: String): Boolean {
        return processCar == processName
    }

    override fun loadDexClass(bridge: DexKitBridge, lpparam: XC_LoadPackage.LoadPackageParam) {
        val classes = bridge.findClass {
            searchPackages = listOf("")
            matcher {
                usingStrings {
                    add("DisplayParams(selectedIndex=", StringMatchType.StartsWith, false)
                }
            }
        }
        if (classes.isEmpty() || classes.size > 1) {
            throw NoSuchMethodException("AaDpiHook: not found DisplayParams class: ${classes.size}")
        }

        val displayParamsClass = loadClass(classes[0].name)
        val candidates = displayParamsClass.declaredConstructors.mapNotNull { ctor ->
            val types = ctor.parameterTypes.mapIndexed { index, type ->
                if (index == 15 && List::class.java.isAssignableFrom(type)) List::class.java.name
                else type.name
            }
            val rank = DisplayParamsPolicy.rank(types, ctor.isSynthetic)
            if (rank == 0) null else ctor to rank
        }
        displayParamsConstructor = candidates.maxByOrNull { it.second }?.first
            ?: throw NoSuchMethodException("AaDpiHook: not found compatible DisplayParams constructor")
        log(tagName, "DisplayParams count=${displayParamsConstructor.parameterCount} synthetic=${displayParamsConstructor.isSynthetic}")
        displayParamsConstructor.isAccessible = true

        val carDisplayClass = loadClass("com.google.android.gms.car.display.CarDisplay")
        carDisplayConstructor = carDisplayClass.declaredConstructors.firstOrNull { ctor ->
            val p = ctor.parameterTypes
            (p.size == 9 || p.size == 10) &&
                p[0].name == "com.google.android.gms.car.display.CarDisplayId" &&
                p[1] == Int::class.javaPrimitiveType &&
                p[2] == Int::class.javaPrimitiveType &&
                p[3] == Point::class.java &&
                p[4] == Rect::class.java &&
                p[5] == Rect::class.java &&
                List::class.java.isAssignableFrom(p[6]) &&
                p[7] == Int::class.javaPrimitiveType &&
                p[8] == String::class.java
        } ?: throw NoSuchMethodException("AaDpiHook: not found compatible CarDisplay constructor")
        carDisplayConstructor.isAccessible = true
    }

    override fun hook(config: SharedPreferences?, lpparam: XC_LoadPackage.LoadPackageParam) {
        AADisplayConfig.AndroidAutoDpi.get(config).also { androidAutoDpi ->
            if (androidAutoDpi < 50) return@also
            displayParamsConstructor.hookAfter { param -> log(tagName, param.thisObject.toString()) }
            carDisplayConstructor.hookAfter { param -> log(tagName, param.thisObject.toString()) }
            displayParamsConstructor.hookBefore { param ->
                param.args[8] = androidAutoDpi
                if (displayParamsConstructor.isSynthetic) {
                    param.args[18] = DisplayParamsPolicy.explicitDpi(param.args[18] as Int)
                }
            }
            carDisplayConstructor.hookBefore { param ->
                if (param.args[1] == 0 && param.args[2] != androidAutoDpi) {
                    param.args[2] = androidAutoDpi
                }
            }
        }
    }
}

