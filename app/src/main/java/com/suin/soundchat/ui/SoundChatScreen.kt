package com.suin.soundchat.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.suin.soundchat.core.ChatBubble
import com.suin.soundchat.core.ChatTab
import com.suin.soundchat.core.SoundChatController
import com.suin.soundchat.core.SoundChatUiState
import com.suin.soundchat.modem.ModemMode
import com.suin.soundchat.modem.ModemModes
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
fun SoundChatScreen(
    controller: SoundChatController
) {
    val state by controller.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            controller.startReceive()
        } else {
            controller.onMicrophoneDenied()
        }
    }

    val onReceiveClick: () -> Unit = {
        if (state.receiving) {
            controller.stopReceive()
        } else {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED

            if (granted) {
                controller.startReceive()
            } else {
                permissionLauncher.launch(
                    Manifest.permission.RECORD_AUDIO
                )
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .imePadding()
            .padding(horizontal = 16.dp)
    ) {
        SoundChatHeader()

        Spacer(Modifier.height(16.dp))

        ChatTabs(
            selected = state.tab,
            onSelected = controller::switchTab
        )

        Spacer(Modifier.height(14.dp))

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            when (state.tab) {
                ChatTab.SEND -> {
                    SendPanel(
                        state = state,
                        onMessageChange = controller::onMessageChange,
                        onModeSelected = controller::selectMode,
                        onSend = controller::send
                    )
                }

                ChatTab.RECEIVE -> {
                    ReceivePanel(
                        state = state,
                        onReceiveClick = onReceiveClick,
                        onClearChat = controller::clearChat
                    )
                }
            }
        }

        SoundChatFooter()
    }
}

@Composable
private fun SoundChatHeader() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 16.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .background(
                        brush = Brush.linearGradient(
                            listOf(Cyan, NeonGreen)
                        ),
                        shape = RoundedCornerShape(3.dp)
                    )
            )

            Text(
                text = "Sound Chat",
                color = TextPrimary,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.5.sp
            )
        }

        Text(
            text = "소리로 주고받는 텍스트 메시지",
            color = TextMuted,
            fontSize = 13.sp
        )

        Spacer(Modifier.height(3.dp))

        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(NeonGreen.copy(alpha = 0.07f))
                .border(
                    1.dp,
                    NeonGreen.copy(alpha = 0.25f),
                    RoundedCornerShape(6.dp)
                )
                .padding(horizontal = 9.dp, vertical = 5.dp)
        ) {
            Text(
                text = "100% 로컬 · 서버 전송 0건",
                color = NeonGreen,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}

@Composable
private fun ChatTabs(
    selected: ChatTab,
    onSelected: (ChatTab) -> Unit
) {
    val shape = RoundedCornerShape(12.dp)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Surface)
            .border(1.dp, Outline, shape)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        ChatTabButton(
            title = "보내기",
            selected = selected == ChatTab.SEND,
            onClick = { onSelected(ChatTab.SEND) },
            modifier = Modifier.weight(1f)
        )

        ChatTabButton(
            title = "받기",
            selected = selected == ChatTab.RECEIVE,
            onClick = { onSelected(ChatTab.RECEIVE) },
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun ChatTabButton(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(8.dp)

    Box(
        modifier = modifier
            .heightIn(min = 44.dp)
            .clip(shape)
            .background(
                if (selected) Cyan.copy(alpha = 0.13f)
                else Color.Transparent
            )
            .border(
                width = 1.dp,
                color = if (selected) Cyan else Color.Transparent,
                shape = shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = title,
            color = if (selected) Cyan else TextMuted,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun SendPanel(
    state: SoundChatUiState,
    onMessageChange: (String) -> Unit,
    onModeSelected: (String) -> Unit,
    onSend: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "받는 기기에서 '수신 대기 시작'을 누른 뒤 30cm 이내에서 재생해 줘.",
            color = TextMuted,
            fontSize = 13.sp,
            lineHeight = 20.sp
        )

        OutlinedTextField(
            value = state.message,
            onValueChange = onMessageChange,
            modifier = Modifier.fillMaxWidth(),
            enabled = !state.sending,
            minLines = 2,
            maxLines = 4,
            singleLine = false,
            textStyle = MaterialTheme.typography.bodyLarge,
            placeholder = {
                Text(
                    text = "보낼 메시지를 입력해 줘",
                    color = TextMuted,
                    fontSize = 14.sp
                )
            },
            shape = RoundedCornerShape(12.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = TextPrimary,
                unfocusedTextColor = TextPrimary,
                disabledTextColor = TextPrimary.copy(alpha = 0.6f),
                focusedContainerColor = Surface,
                unfocusedContainerColor = Surface,
                disabledContainerColor = Surface,
                focusedBorderColor = Cyan,
                unfocusedBorderColor = Outline,
                disabledBorderColor = Outline,
                cursorColor = Cyan
            )
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${state.remainingChars}자 남음",
                color = if (state.remainingChars == 0) Warn else TextMuted,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace
            )

            Text(
                text = "${state.utf8Bytes} B · UTF-8",
                color = TextMuted,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace
            )

            Text(
                text = String.format(
                    Locale.US,
                    "%.2f초",
                    state.estimatedSeconds
                ),
                color = Mint,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold
            )
        }

        SectionTitle("전송 모드")

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ModemModes.ALL.forEach { mode ->
                ModeCard(
                    mode = mode,
                    selected = state.modeKey == mode.key,
                    enabled = !state.sending,
                    onClick = { onModeSelected(mode.key) },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        Button(
            onClick = onSend,
            enabled = !state.sending,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Cyan,
                contentColor = Background,
                disabledContainerColor = SurfaceVariant,
                disabledContentColor = TextMuted
            )
        ) {
            Text(
                text = if (state.sending) {
                    "소리 전송 중..."
                } else {
                    "소리로 전송"
                },
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
        }

        SendProgress(state)

        if (state.sendNotice.isNotEmpty()) {
            NoticeText(state.sendNotice)
        }

        OscilloscopeWaveform(
            samples = state.txWaveform,
            active = state.sending,
            label = "TX"
        )
    }
}

@Composable
private fun ModeCard(
    mode: ModemMode,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = if (mode == ModemModes.ROBUST) NeonGreen else Cyan
    val shape = RoundedCornerShape(12.dp)

    Column(
        modifier = modifier
            .clip(shape)
            .background(
                if (selected) SurfaceVariant else Surface
            )
            .border(
                1.dp,
                if (selected) accent else Outline,
                shape
            )
            .clickable(
                enabled = enabled,
                onClick = onClick
            )
            .padding(horizontal = 7.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(
                        color = if (selected) accent else Outline,
                        shape = RoundedCornerShape(50)
                    )
            )

            Text(
                text = mode.label,
                color = if (selected) accent else TextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        Text(
            text = mode.bandText,
            color = TextMuted,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp
        )

        Text(
            text = when (mode) {
                ModemModes.ROBUST -> "잔향·잡음에 강한 추천 모드"
                ModemModes.AUDIBLE -> "가벼운 가청 신호"
                else -> "귀에 덜 들리는 신호"
            },
            color = if (mode == ModemModes.ROBUST) NeonGreen else TextMuted,
            fontSize = 11.sp,
            lineHeight = 16.sp
        )
    }
}

@Composable
private fun SendProgress(
    state: SoundChatUiState
) {
    val progress = state.sendPercent
        .coerceIn(0, 100) / 100f

    val statusColor = when {
        state.sendPercent == 100 && !state.sending -> NeonGreen
        state.sending -> Cyan
        state.sendNotice.isNotEmpty() -> Warn
        else -> TextMuted
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = state.sendStatus,
                color = statusColor,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace
            )

            Text(
                text = "${state.sendPercent.coerceIn(0, 100)}%",
                color = statusColor,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold
            )
        }

        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(50)),
            color = if (progress >= 1f) NeonGreen else Cyan,
            trackColor = SurfaceVariant
        )

        if (state.sendPhase.isNotEmpty()) {
            Text(
                text = "단계 · ${state.sendPhase}",
                color = TextMuted,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}

@Composable
private fun ReceivePanel(
    state: SoundChatUiState,
    onReceiveClick: () -> Unit,
    onClearChat: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Button(
            onClick = onReceiveClick,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (state.receiving) {
                    Danger
                } else {
                    Cyan
                },
                contentColor = Background
            )
        ) {
            Text(
                text = if (state.receiving) {
                    "수신 중지"
                } else {
                    "수신 대기 시작"
                },
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
        }

        ReceiveSignal(state)

        OscilloscopeWaveform(
            samples = state.rxWaveform,
            active = state.receiving,
            label = "RX"
        )

        if (state.rxNotice.isNotEmpty()) {
            NoticeText(state.rxNotice)
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SectionTitle("받은 메시지")

                Text(
                    text = "${state.bubbles.size}",
                    color = Mint,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace
                )
            }

            TextButton(
                onClick = onClearChat,
                enabled = state.bubbles.isNotEmpty(),
                contentPadding = PaddingValues(
                    horizontal = 8.dp,
                    vertical = 4.dp
                ),
                colors = ButtonDefaults.textButtonColors(
                    contentColor = TextMuted,
                    disabledContentColor = TextMuted.copy(alpha = 0.35f)
                )
            ) {
                Text(
                    text = "대화 지우기",
                    fontSize = 12.sp
                )
            }
        }

        if (state.bubbles.isEmpty()) {
            EmptyChat(
                modifier = Modifier.weight(1f)
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 8.dp)
            ) {
                items(
                    items = state.bubbles,
                    key = { bubble -> bubble.id }
                ) { bubble ->
                    ReceivedMessageBubble(bubble)
                }
            }
        }
    }
}

@Composable
private fun ReceiveSignal(
    state: SoundChatUiState
) {
    val level = state.rxLevel.coerceIn(0f, 1f)

    val statusColor = when {
        state.rxStatus == "수신 완료" -> NeonGreen
        state.receiving -> Cyan
        else -> TextMuted
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .background(
                            statusColor,
                            RoundedCornerShape(50)
                        )
                )

                Text(
                    text = state.rxStatus,
                    color = statusColor,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace
                )
            }

            Text(
                text = "${state.rxHz.coerceAtLeast(0)} Hz",
                color = if (state.receiving) Mint else TextMuted,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .clip(RoundedCornerShape(50))
                .background(SurfaceVariant)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(level)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(50))
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                Cyan,
                                Mint,
                                NeonGreen
                            )
                        )
                    )
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "SIGNAL",
                color = TextMuted,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                letterSpacing = 0.8.sp
            )

            Text(
                text = "${(level * 100).toInt()}%",
                color = TextMuted,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}

@Composable
private fun EmptyChat(
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(12.dp)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Surface)
            .border(1.dp, Outline, shape)
            .padding(16.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "아직 받은 메시지가 없어. 받는 기기에서 '수신 대기 시작'을 누르고 소리를 들려줘.",
            color = TextMuted,
            fontSize = 13.sp,
            lineHeight = 21.sp,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun ReceivedMessageBubble(
    bubble: ChatBubble
) {
    val clipboard = LocalClipboardManager.current

    var copyStatus by remember(bubble.id) {
        mutableStateOf("")
    }

    var copyAttempt by remember(bubble.id) {
        mutableStateOf(0)
    }

    LaunchedEffect(copyAttempt) {
        if (copyAttempt > 0) {
            delay(1600L)
            copyStatus = ""
        }
    }

    val shape = RoundedCornerShape(12.dp)

    val modeColor = when (bubble.modeKey) {
        ModemModes.ROBUST.key -> NeonGreen
        ModemModes.HIGH.key -> Mint
        else -> Cyan
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Surface)
            .border(1.dp, Outline, shape)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = bubble.time,
                color = TextMuted,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace
            )

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(modeColor.copy(alpha = 0.08f))
                    .border(
                        1.dp,
                        modeColor.copy(alpha = 0.3f),
                        RoundedCornerShape(5.dp)
                    )
                    .padding(horizontal = 7.dp, vertical = 3.dp)
            ) {
                Text(
                    text = bubble.modeLabel,
                    color = modeColor,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium
                )
            }

            Spacer(Modifier.weight(1f))

            TextButton(
                onClick = {
                    copyStatus = try {
                        clipboard.setText(
                            AnnotatedString(bubble.text)
                        )
                        "복사됨"
                    } catch (_: Exception) {
                        "복사 실패"
                    }

                    copyAttempt++
                },
                modifier = Modifier.heightIn(min = 36.dp),
                contentPadding = PaddingValues(
                    horizontal = 8.dp,
                    vertical = 4.dp
                ),
                colors = ButtonDefaults.textButtonColors(
                    contentColor = when (copyStatus) {
                        "복사됨" -> NeonGreen
                        "복사 실패" -> Warn
                        else -> TextMuted
                    }
                )
            ) {
                Text(
                    text = copyStatus.ifEmpty { "복사" },
                    fontSize = 11.sp
                )
            }
        }

        SelectionContainer {
            Text(
                text = bubble.text,
                color = TextPrimary,
                fontSize = 15.sp,
                lineHeight = 23.sp
            )
        }
    }
}

@Composable
private fun SectionTitle(
    title: String
) {
    Text(
        text = title,
        color = TextPrimary,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold
    )
}

@Composable
private fun NoticeText(
    message: String
) {
    val shape = RoundedCornerShape(8.dp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Warn.copy(alpha = 0.06f))
            .border(
                1.dp,
                Warn.copy(alpha = 0.22f),
                shape
            )
            .padding(horizontal = 12.dp, vertical = 9.dp)
    ) {
        Text(
            text = message,
            color = Warn,
            fontSize = 12.sp,
            lineHeight = 18.sp
        )
    }
}

@Composable
private fun SoundChatFooter() {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        HorizontalDivider(
            color = Outline,
            thickness = 1.dp
        )

        Text(
            text = "dev._.yoon / 데브윤",
            color = TextMuted,
            fontSize = 12.sp,
            fontFamily = FontFamily.Monospace,
            letterSpacing = 1.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(vertical = 12.dp)
        )
    }
}
