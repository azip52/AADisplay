package io.github.nitsuya.aa.display.ui.aa

import androidx.fragment.app.FragmentManager
import androidx.fragment.app.add
import androidx.fragment.app.commit
import io.github.nitsuya.aa.display.CoreApi
import io.github.nitsuya.aa.display.R
import io.github.nitsuya.aa.display.ui.aa.fragment.AaMainFragment
import io.github.nitsuya.aa.display.ui.aa.fragment.AaRecentTaskFragment

object AaDisplayActivityKt {

    fun pressKey(manager: FragmentManager, action: Int) {
        if (manager.isStateSaved || manager.isDestroyed) return
        val top = manager.fragments.lastOrNull { it.isVisible }
        if (top is AaRecentTaskFragment) {
            if (action == android.view.KeyEvent.KEYCODE_BACK) hideRecentTask(manager)
            return
        }
        (top as? AaMainFragment)?.forwardKey(action)
    }

    fun toggleDisplayPower(){
        CoreApi.toggleDisplayPower()
    }

    fun toast(msg: String){
        CoreApi.toast(msg)
    }

    fun showMain(fragmentManager: FragmentManager){
        // A restored car activity may already own the output and its control receiver.
        if (fragmentManager.fragments.any { it is AaMainFragment }) return
        fragmentManager.commit {
            setReorderingAllowed(true)
            add<AaMainFragment>(R.id.fragment_container_view)
        }
    }

    fun showRecentTask(fragmentManager: FragmentManager){
        val fragment = fragmentManager.findFragmentByTag("RecentTask")
        if(fragment == null){
            fragmentManager.commit {
                setReorderingAllowed(true)
                add<AaRecentTaskFragment>(R.id.fragment_container_view, "RecentTask")
            }
        } else {
            hideRecentTask(fragmentManager)
        }
    }

    fun hideRecentTask(fragmentManager: FragmentManager){
        val fragment = fragmentManager.findFragmentByTag("RecentTask") ?: return
        fragmentManager.commit {
            setReorderingAllowed(true)
            remove(fragment)
        }
    }

}
