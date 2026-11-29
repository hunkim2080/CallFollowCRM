package com.detailline.callfollowcrm.debug

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.detailline.callfollowcrm.presentation.component.DefaultSmsBanner
import com.detailline.callfollowcrm.presentation.component.DefaultSmsLockedEmpty
import com.detailline.callfollowcrm.presentation.theme.CallFollowCrmTheme
import com.detailline.callfollowcrm.presentation.theme.TossGrayBg

/**
 * 디버그 전용 — 기본 문자앱 유도 UI(배너 + 잠긴 상담함)를 에뮬레이터에 띄워 **눈으로 확인**하는 하네스.
 *   adb shell am start -n com.detailline.callfollowcrm/com.detailline.callfollowcrm.debug.DefaultSmsPreviewActivity
 */
class DefaultSmsPreviewActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            CallFollowCrmTheme {
                Column(
                    Modifier.fillMaxSize().background(TossGrayBg).verticalScroll(rememberScrollState())
                        .padding(vertical = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Text("── ① 상담함 상단 배너 ──", fontSize = 12.sp, color = Color.Gray,
                        modifier = Modifier.padding(horizontal = 16.dp))
                    DefaultSmsBanner(onEnable = {})
                    Spacer(Modifier.height(8.dp))
                    Text("── ② 잠긴 상담함(빈 화면) ──", fontSize = 12.sp, color = Color.Gray,
                        modifier = Modifier.padding(horizontal = 16.dp))
                    DefaultSmsLockedEmpty(onEnable = {})
                }
            }
        }
    }
}
