package com.wuyi.jianzhi

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.wuyi.jianzhi.ui.AppRoot
import com.wuyi.jianzhi.ui.theme.JianzhiTheme
import com.wuyi.jianzhi.util.AppMetaCache

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppMetaCache.ensureReceiver(this)
        enableEdgeToEdge()
        setContent {
            JianzhiTheme {
                AppRoot(vm)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.onResume()
    }
}
