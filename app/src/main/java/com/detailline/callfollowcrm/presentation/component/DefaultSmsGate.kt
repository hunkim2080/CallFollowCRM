package com.detailline.callfollowcrm.presentation.component

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.detailline.callfollowcrm.presentation.theme.AppShape
import com.detailline.callfollowcrm.presentation.theme.AppSpace
import com.detailline.callfollowcrm.presentation.theme.AppTheme
import com.detailline.callfollowcrm.presentation.theme.AppType
import com.detailline.callfollowcrm.presentation.theme.TossBlue
import com.detailline.callfollowcrm.util.DefaultSmsAppHelper

/**
 * 📨 **기본 문자앱 유도 — "열어두되 끈질기게"** (2026-11-29 사장님 승인 · 프로토 37MkxDovFbZ8HiYoifWNPX)
 *
 * 왜: 기본 문자앱이 아니면 **상담함(문자 자동 분류)** 이 안 켜진다 = 우리 정체성이 사라진다.
 *   그렇다고 문을 닫지(강제) 않는다. 대신 ① 상담함 상단 **배너**로 상시 따라붙고,
 *   ② 상담함이 비면 **'잠긴 미리보기'** 로 "켜면 뭐가 좋은지" 를 판다.
 *
 * §12: 배너와 잠긴화면이 **같은 '켜기' 동작·판정**을 쓰므로 여기 한곳에 둔다.
 *   감지/요청 자체는 [DefaultSmsAppHelper] 재사용(새로 안 짬). 빈화면 틀은 [MascotEmptyState] 재사용.
 */

/** 지금 우리가 기본 문자앱인가 — 설정창 다녀오면 ON_RESUME 에 다시 읽어 즉시 반영. */
@Composable
fun rememberIsDefaultSmsApp(): Boolean {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var isDefault by remember { mutableStateOf(DefaultSmsAppHelper.isCurrentDefault(ctx)) }
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) {
                isDefault = DefaultSmsAppHelper.isCurrentDefault(ctx)
            }
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    return isDefault
}

/** '기본 문자앱으로 켜기' 한 동작 — 시스템 다이얼로그(없으면 기본앱 설정)로. 배너·잠긴화면 공용. */
@Composable
fun rememberEnableDefaultSms(): () -> Unit {
    val ctx = LocalContext.current
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { /* 결과는 ON_RESUME 가 다시 읽는다(rememberIsDefaultSmsApp) */ }
    return remember(ctx) {
        {
            val act = ctx as? Activity
            val intent = act?.let { DefaultSmsAppHelper.createRequestIntent(it) }
            if (intent != null) {
                runCatching { launcher.launch(intent) }
                    .onFailure { openDefaultAppsSettings(ctx) }
            } else {
                openDefaultAppsSettings(ctx)
            }
        }
    }
}

private fun openDefaultAppsSettings(ctx: Context) {
    runCatching {
        ctx.startActivity(
            Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.onFailure {
        runCatching {
            ctx.startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + ctx.packageName)
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
}

/** 상담함 상단 상시 배너 — 기본앱 아닐 때만 부른다. 앰버(가벼운 주의) + 파란 [켜기]. */
@Composable
fun DefaultSmsBanner(onEnable: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = AppSpace.s16, vertical = AppSpace.s8)
            .clip(AppShape.md)
            .background(AppTheme.colors.cautionBg)
            .clickable { onEnable() }
            .padding(start = AppSpace.s12, end = AppSpace.s8, top = AppSpace.s12, bottom = AppSpace.s12),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                "상담함이 아직 꺼져 있어요",
                style = AppType.headline,
                color = AppTheme.colors.text
            )
            Spacer(Modifier.height(AppSpace.s2))
            Text(
                "기본 문자앱으로 켜면 고객 문자가 자동 정리돼요",
                style = AppType.caption,
                color = AppTheme.colors.cautionText
            )
        }
        Spacer(Modifier.width(AppSpace.s8))
        Row(
            Modifier
                .clip(AppShape.sm)
                .background(TossBlue)
                .clickable { onEnable() }
                .padding(horizontal = AppSpace.s16, vertical = AppSpace.s8),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Text("켜기", style = AppType.label, color = Color.White)
        }
    }
}

/**
 * 상담함이 비었을 때 '잠긴 미리보기' — 막내가 "켜면 여기 쌓여요" 로 판다.
 *   빈화면 틀은 [MascotEmptyState] 재사용(같은 패키지) + 아래 [TossPrimaryButton].
 */
@Composable
fun DefaultSmsLockedEmpty(onEnable: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        MascotEmptyState(
            speech = "여기에 고객 문자가\n저절로 쌓여요",
            sub = "기본 문자앱으로 켜면 들어오는 문자가\n알아서 상담·문자함으로 정리돼요"
        )
        TossPrimaryButton(
            text = "기본 문자앱으로 켜기",
            onClick = onEnable,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AppSpace.s32)
        )
    }
}
