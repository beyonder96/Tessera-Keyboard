package com.example.activity

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.lumina.*
import com.example.ui.theme.*
import com.example.ui.widget.KeyboardLivePreview
import com.example.update.AppUpdateInfo
import com.example.update.TesseraKeyboardUpdatePill
import kotlinx.coroutines.launch

/**
 * Barra superior de identidade "Tessera." inspirada no Tessera Core (Tessera Launcher).
 */
@Composable
fun TesseraCoreTopBar(
    subtitleTag: String = "KEYBOARD",
    updateInfo: AppUpdateInfo? = null,
    onUpdatePillClick: () -> Unit = {}
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = buildAnnotatedString {
                    withStyle(
                        SpanStyle(
                            color = LuminaTokens.TextPureLight,
                            fontWeight = FontWeight.Black,
                            fontFamily = FontFamily.Serif
                        )
                    ) {
                        append("Tessera")
                    }
                    withStyle(
                        SpanStyle(
                            color = LuminaTokens.TextPureLight,
                            fontWeight = FontWeight.Black,
                            fontFamily = FontFamily.Serif
                        )
                    ) {
                        append(".")
                    }
                },
                fontSize = 28.sp,
                letterSpacing = (-0.6).sp
            )

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(LuminaTokens.TesseraCardBg)
                    .border(1.dp, LuminaTokens.TesseraCardBorder, RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text(
                    text = subtitleTag,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.3.sp
                    ),
                    color = LuminaTokens.TextMutedSecondary
                )
            }
        }

        TesseraKeyboardUpdatePill(
            updateInfo = updateInfo,
            onClick = onUpdatePillClick
        )
    }
}

@Composable
fun TabHeader(title: String, subtitle: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 4.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium.copy(
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.4).sp
            ),
            color = LuminaTokens.TextPureLight
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
            color = LuminaTokens.TextMutedSecondary
        )
    }
}

@Composable
fun TabHomeContent(
    keyboardTheme: String,
    keyShape: String,
    keyHints: Boolean,
    keyboardScale: Float,
    isEnabled: Boolean,
    isSelected: Boolean,
    onEnableKeyboardClick: () -> Unit,
    onSelectKeyboardClick: () -> Unit,
    numberRow: Boolean = false,
    abnt2Layout: Boolean = false,
    showPeriodKey: Boolean = true,
    updateInfo: AppUpdateInfo? = null,
    onUpdatePillClick: () -> Unit = {}
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .padding(horizontal = 18.dp)
            .padding(top = 8.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        TesseraCoreTopBar(
            subtitleTag = "TECLADO",
            updateInfo = updateInfo,
            onUpdatePillClick = onUpdatePillClick
        )

        TesseraHeader()

        Column(modifier = Modifier.fillMaxWidth()) {
            TesseraSectionHeader(title = "STATUS DO TECLADO")
            KeyboardStatusCard(
                isEnabled = isEnabled,
                isSelected = isSelected,
                onEnableClick = onEnableKeyboardClick,
                onSelectClick = onSelectKeyboardClick
            )
        }

        Column(modifier = Modifier.fillMaxWidth()) {
            TesseraSectionHeader(title = "PRÉVIA DO TECLADO")
            KeyboardLivePreview(
                themeName = keyboardTheme,
                keyShape = keyShape,
                keyHints = keyHints,
                numberRow = numberRow,
                abnt2Layout = abnt2Layout,
                showPeriodKey = showPeriodKey,
                scale = keyboardScale.coerceIn(0.85f, 1.25f),
                modifier = Modifier.fillMaxWidth()
            )
        }

        PlaygroundSection(isEnabled = isEnabled && isSelected)

        Text(
            text = "Tessera • Feito para digitar com naturalidade",
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
            color = LuminaTokens.TextDimTertiary,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp)
        )
    }
}

@Composable
fun TabTypingContent(
    autocorrect: Boolean,
    onAutocorrectChange: (Boolean) -> Unit,
    smartAbbr: Boolean,
    onSmartAbbrChange: (Boolean) -> Unit,
    doubleSpacePeriod: Boolean,
    onDoubleSpacePeriodChange: (Boolean) -> Unit,
    autoCap: Boolean,
    onAutoCapChange: (Boolean) -> Unit,
    keyPopup: Boolean,
    onKeyPopupChange: (Boolean) -> Unit,
    numberRow: Boolean,
    onNumberRowChange: (Boolean) -> Unit,
    abnt2Layout: Boolean = false,
    onAbnt2LayoutChange: (Boolean) -> Unit = {},
    glideTyping: Boolean,
    onGlideTypingChange: (Boolean) -> Unit,
    keyHints: Boolean,
    onKeyHintsChange: (Boolean) -> Unit,
    suggestScreenshots: Boolean,
    hasScreenshotPermission: Boolean,
    hasPartialScreenshotPermission: Boolean = false,
    onRequestScreenshotPermission: () -> Unit,
    onSuggestScreenshotsChange: (Boolean) -> Unit,
    flickAccents: Boolean,
    onFlickAccentsChange: (Boolean) -> Unit,
    swipeDownHide: Boolean,
    onSwipeDownHideChange: (Boolean) -> Unit,
    undoDelete: Boolean,
    onUndoDeleteChange: (Boolean) -> Unit,
    hapticFeedback: Boolean,
    onHapticFeedbackChange: (Boolean) -> Unit,
    hapticDurationMs: Int,
    onHapticDurationChange: (Int) -> Unit,
    soundFeedback: Boolean,
    onSoundFeedbackChange: (Boolean) -> Unit,
    hasMicPermission: Boolean,
    onRequestMicPermission: () -> Unit,
    soundProfile: String = "thock",
    onSoundProfileChange: (String) -> Unit = {},
    adaptiveHitboxes: Boolean = true,
    onAdaptiveHitboxesChange: (Boolean) -> Unit = {},
    ghostTyping: Boolean = false,
    onGhostTypingChange: (Boolean) -> Unit = {},
    enterMode: String = "auto",
    onEnterModeChange: (String) -> Unit = {},
    showPeriodKey: Boolean = true,
    onShowPeriodKeyChange: (Boolean) -> Unit = {},
    adaptiveAiEvolution: Boolean = true,
    onAdaptiveAiEvolutionChange: (Boolean) -> Unit = {},
    aiParticipative: Boolean = true,
    onAiParticipativeChange: (Boolean) -> Unit = {},
    aiPassiveContinuous: Boolean = false,
    onAiPassiveContinuousChange: (Boolean) -> Unit = {},
    aiProvider: String = "groq",
    onAiProviderChange: (String) -> Unit = {},
    groqApiKey: String = "",
    onGroqApiKeyChange: (String) -> Unit = {},
    geminiApiKey: String = "",
    onGeminiApiKeyChange: (String) -> Unit = {}
) {
    val context = androidx.compose.ui.platform.LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .padding(horizontal = 18.dp)
            .padding(top = 8.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        TabHeader(
            title = "Digitação & Recursos",
            subtitle = "Preenchimento automático do Google, gestos, layout e resposta ao toque"
        )

        // CATEGORIA 0: PREENCHIMENTO AUTOMÁTICO GOOGLE (SENHAS, CARTÕES & OTP)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            val isAutofillActive = remember {
                try {
                    val afm = context.getSystemService(android.view.autofill.AutofillManager::class.java)
                    afm?.hasEnabledAutofillServices() == true
                } catch (_: Exception) {
                    false
                }
            }
            Column(modifier = Modifier.fillMaxWidth()) {
                TesseraSectionHeader(title = "PREENCHIMENTO AUTOMÁTICO DO GOOGLE")
                TesseraGroupCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(LuminaTokens.TesseraIconCircleBg)
                                    .border(0.5.dp, Color(0x20FFFFFF), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Key,
                                    contentDescription = "Senhas e Cartões",
                                    tint = if (isAutofillActive) LuminaTokens.LuminaEmerald else LuminaTokens.LuminaCyan,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (isAutofillActive) "Senhas e Cartões Integrados" else "Ativar Preenchimento do Google",
                                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                                    color = LuminaTokens.TextPureLight
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "Suas senhas salvas, cartões da Carteira do Google e códigos SMS aparecem na barra superior do teclado.",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.5.sp, lineHeight = 16.sp),
                                    color = LuminaTokens.TextMutedSecondary
                                )
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                try {
                                    val intent = android.content.Intent(android.provider.Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE).apply {
                                        data = android.net.Uri.parse("package:com.google.android.gms")
                                        addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                    context.startActivity(intent)
                                } catch (_: Exception) {
                                    try {
                                        context.startActivity(
                                            android.content.Intent(android.provider.Settings.ACTION_SETTINGS)
                                                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                        )
                                    } catch (_: Exception) {}
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, LuminaTokens.TesseraCardBorder),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = LuminaTokens.LuminaCyan),
                            modifier = Modifier.fillMaxWidth().height(38.dp)
                        ) {
                            Text(
                                text = if (isAutofillActive) "Gerenciar Serviço de Preenchimento" else "Escolher Google como Preenchimento",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
                            )
                        }
                    }
                }
            }
        }

        // CATEGORIA 1: ASSISTENTE DE ESCRITA (IA)
        Column(modifier = Modifier.fillMaxWidth()) {
            TesseraSectionHeader(title = "ASSISTENTE DE ESCRITA (IA)")
            TesseraGroupCard {
                TesseraSwitchRow(
                    icon = Icons.Outlined.AutoAwesome,
                    title = "Ativar Assistente de IA",
                    subtitle = "Exibe a varinha mágica na barra e aceita comandos (@corrigir, @versiculo, @ia)",
                    checked = aiParticipative,
                    onCheckedChange = onAiParticipativeChange
                )

                if (aiParticipative) {
                    TesseraItemDivider(withIconOffset = true)

                    TesseraSwitchRow(
                        icon = Icons.Outlined.Psychology,
                        title = "Evolução Adaptativa da IA",
                        subtitle = "A IA adapta tom, vocabulário e concisão ao seu uso real (privacidade local)",
                        checked = adaptiveAiEvolution,
                        onCheckedChange = onAdaptiveAiEvolutionChange
                    )

                    TesseraItemDivider(withIconOffset = false)

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Provedor de IA",
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = LuminaTokens.TextPureLight
                        )

                        TesseraSegmentedControl(
                            options = listOf(
                                "groq" to "Groq (Llama / Qwen)",
                                "gemini" to "Google Gemini"
                            ),
                            selectedValue = aiProvider,
                            onValueSelected = onAiProviderChange
                        )

                        Spacer(modifier = Modifier.height(2.dp))

                        var currentKeyInput by remember(if (aiProvider == "groq") groqApiKey else geminiApiKey) {
                            mutableStateOf(if (aiProvider == "groq") groqApiKey else geminiApiKey)
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (aiProvider == "groq") "Chave de API da Groq" else "Chave de API do Google Gemini",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = LuminaTokens.TextPureLight
                            )
                            Text(
                                text = if (aiProvider == "groq") "console.groq.com" else "aistudio.google.com",
                                style = MaterialTheme.typography.labelSmall,
                                color = LuminaTokens.LuminaCyan
                            )
                        }

                        OutlinedTextField(
                            value = currentKeyInput,
                            onValueChange = {
                                val cleaned = it.trim().removePrefix("Bearer ").removePrefix("bearer ").trim()
                                currentKeyInput = cleaned
                                com.example.engine.ParticipativeAiEngine.resetModelCache()
                                if (aiProvider == "groq") onGroqApiKeyChange(cleaned) else onGeminiApiKeyChange(cleaned)
                            },
                            placeholder = {
                                Text(
                                    if (aiProvider == "groq") "gsk_..." else "AIzaSy...",
                                    color = LuminaTokens.TextDimTertiary
                                )
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = LuminaTokens.LuminaCyan,
                                unfocusedBorderColor = LuminaTokens.TesseraCardBorder,
                                focusedContainerColor = LuminaTokens.TesseraPillTrackBg,
                                unfocusedContainerColor = LuminaTokens.TesseraPillTrackBg,
                                focusedTextColor = LuminaTokens.TextPureLight,
                                unfocusedTextColor = LuminaTokens.TextPureLight,
                                cursorColor = LuminaTokens.LuminaCyan
                            )
                        )

                        var testStatus by remember { mutableStateOf<String?>(null) }
                        var isTesting by remember { mutableStateOf(false) }
                        val coroutineScope = rememberCoroutineScope()

                        Button(
                            onClick = {
                                val activeKey = currentKeyInput.trim()
                                if (activeKey.isBlank()) {
                                    testStatus = "⚠️ Insira a chave antes de testar"
                                    return@Button
                                }
                                isTesting = true
                                testStatus = "Testando conexão com a IA..."
                                coroutineScope.launch {
                                    try {
                                        val result = com.example.engine.ParticipativeAiEngine.processText(
                                            rawInput = "@versiculo posso todas as coisas",
                                            isPassiveModeEnabled = false,
                                            provider = aiProvider,
                                            apiKey = activeKey
                                        )
                                        isTesting = false
                                        testStatus = if (result != null && !result.isError) {
                                            val modelTag = result.modelUsed?.let { "[$it] " } ?: ""
                                            "✓ Conexão OK! ${modelTag}Resposta: ${result.suggestionText.take(45)}..."
                                        } else {
                                            result?.displayLabel ?: "⚠️ Erro ao conectar com o provedor"
                                        }
                                    } catch (e: Exception) {
                                        isTesting = false
                                        testStatus = "⚠️ Falha: ${e.message}"
                                    }
                                }
                            },
                            enabled = !isTesting && currentKeyInput.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = LuminaTokens.TesseraPillActiveBg,
                                contentColor = LuminaTokens.LuminaCyan,
                                disabledContainerColor = LuminaTokens.TesseraPillTrackBg,
                                disabledContentColor = LuminaTokens.TextDimTertiary
                            ),
                            border = BorderStroke(1.dp, LuminaTokens.TesseraPillActiveBorder),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(42.dp)
                        ) {
                            Text(
                                text = if (isTesting) "Testando conexão..." else "Testar Conexão com a IA",
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        if (testStatus != null) {
                            Text(
                                text = testStatus!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (testStatus!!.startsWith("✓")) LuminaTokens.LuminaEmerald else LuminaTokens.LuminaCrimson
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                "🪄 Varinha" to "Revisão IA",
                                "@corrigir" to "Gramática",
                                "@versiculo" to "Bíblia",
                                "@ia" to "Assistente"
                            ).forEach { (cmd, desc) ->
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(LuminaTokens.TesseraPillTrackBg)
                                        .border(1.dp, LuminaTokens.TesseraCardBorder, RoundedCornerShape(10.dp))
                                        .padding(vertical = 6.dp, horizontal = 4.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(
                                            text = cmd,
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = LuminaTokens.LuminaCyan
                                        )
                                        Text(
                                            text = desc,
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                            color = LuminaTokens.TextMutedSecondary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // CATEGORIA 2: ESCRITA & LAYOUT
        Column(modifier = Modifier.fillMaxWidth()) {
            TesseraSectionHeader(title = "ESCRITA & LAYOUT")
            TesseraGroupCard {
                TesseraSwitchRow(
                    icon = Icons.Outlined.GridView,
                    title = "Toque Inteligente Adaptativo",
                    subtitle = "Ajusta automaticamente a área das letras prováveis para reduzir erros de digitação",
                    checked = adaptiveHitboxes,
                    onCheckedChange = onAdaptiveHitboxesChange
                )
                TesseraItemDivider(withIconOffset = true)

                TesseraSwitchRow(
                    icon = Icons.Outlined.Spellcheck,
                    title = "Correção Automática",
                    subtitle = "Corrige palavras comuns ao pressionar a barra de espaço",
                    checked = autocorrect,
                    onCheckedChange = onAutocorrectChange
                )
                TesseraItemDivider(withIconOffset = true)

                TesseraSwitchRow(
                    icon = Icons.Outlined.AutoFixHigh,
                    title = "Ghost Typing (Predição Fantasma)",
                    subtitle = "Sugestão em cinza após o cursor; deslize à direita no Espaço para aceitar",
                    checked = ghostTyping,
                    onCheckedChange = onGhostTypingChange
                )
                TesseraItemDivider(withIconOffset = true)

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.KeyboardReturn,
                            contentDescription = null,
                            tint = LuminaTokens.LuminaCyan,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Comportamento do Botão Enter",
                                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                                color = LuminaTokens.TextPureLight
                            )
                            Text(
                                text = when (enterMode) {
                                    "send_first" -> "Toque envia / executa ação; segurar pula linha"
                                    "newline_first" -> "Toque pula linha; segurar envia / executa ação"
                                    else -> "Automático: pula linha em textos/notas e envia em chats/buscas (segurar faz o inverso)"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = LuminaTokens.TextMutedSecondary
                            )
                        }
                    }
                    TesseraSegmentedControl(
                        options = listOf(
                            "auto" to "Automático",
                            "send_first" to "Enviar",
                            "newline_first" to "Pular linha"
                        ),
                        selectedValue = enterMode,
                        onValueSelected = onEnterModeChange
                    )
                }
                TesseraItemDivider(withIconOffset = true)

                TesseraSwitchRow(
                    icon = Icons.Outlined.FastForward,
                    title = "Abreviações Rápidas",
                    subtitle = "Expande vc ➔ você, tbm ➔ também, pq ➔ porque instantaneamente",
                    checked = smartAbbr,
                    onCheckedChange = onSmartAbbrChange
                )
                TesseraItemDivider(withIconOffset = true)

                TesseraSwitchRow(
                    icon = Icons.Outlined.SpaceBar,
                    title = "Ponto com Duplo Espaço",
                    subtitle = "Insere ponto final e espaço ao tocar duas vezes na barra de espaço",
                    checked = doubleSpacePeriod,
                    onCheckedChange = onDoubleSpacePeriodChange
                )
                TesseraItemDivider(withIconOffset = true)

                TesseraSwitchRow(
                    icon = Icons.Outlined.HorizontalRule,
                    title = "Tecla de Ponto (.) ao Lado do Espaço",
                    subtitle = "Desative para estender ainda mais a barra de espaço (mantém '.' em links e e-mails)",
                    checked = showPeriodKey,
                    onCheckedChange = onShowPeriodKeyChange
                )
                TesseraItemDivider(withIconOffset = true)

                TesseraSwitchRow(
                    icon = Icons.Outlined.Title,
                    title = "Primeira Letra Maiúscula",
                    subtitle = "Capitalização automática no início de frases",
                    checked = autoCap,
                    onCheckedChange = onAutoCapChange
                )
                TesseraItemDivider(withIconOffset = true)

                TesseraSwitchRow(
                    icon = Icons.Outlined.Pin,
                    title = "Linha Numérica Superior",
                    subtitle = "Exibe uma linha dedicada de 1 a 0 acima das letras",
                    checked = numberRow,
                    onCheckedChange = onNumberRowChange
                )
                TesseraItemDivider(withIconOffset = true)

                TesseraSwitchRow(
                    icon = Icons.Outlined.Keyboard,
                    title = "Teclado ABNT2 (com tecla Ç)",
                    subtitle = "Mostra a tecla Ç ao lado do L; desligado, deslize no C para Ç",
                    checked = abnt2Layout,
                    onCheckedChange = onAbnt2LayoutChange
                )
                TesseraItemDivider(withIconOffset = true)

                TesseraSwitchRow(
                    icon = Icons.Outlined.Subtitles,
                    title = "Sub-legendas nas Teclas",
                    subtitle = "Exibe símbolos secundários no canto superior das teclas",
                    checked = keyHints,
                    onCheckedChange = onKeyHintsChange
                )
                TesseraItemDivider(withIconOffset = true)

                TesseraSwitchRow(
                    icon = Icons.Outlined.Visibility,
                    title = "Balão ao Tocar na Tecla",
                    subtitle = "Mostra a letra ampliada acima do dedo ao digitar",
                    checked = keyPopup,
                    onCheckedChange = onKeyPopupChange
                )
            }
        }

        // CATEGORIA 3: GESTOS & ÁREA DE TRANSFERÊNCIA
        Column(modifier = Modifier.fillMaxWidth()) {
            TesseraSectionHeader(title = "GESTOS & ÁREA DE TRANSFERÊNCIA")
            TesseraGroupCard {
                TesseraSwitchRow(
                    icon = Icons.Outlined.Gesture,
                    title = "Digitação por Deslize",
                    subtitle = "Deslize o dedo continuamente pelas letras para formar palavras",
                    checked = glideTyping,
                    onCheckedChange = onGlideTypingChange
                )
                TesseraItemDivider(withIconOffset = true)

                TesseraSwitchRow(
                    icon = Icons.Outlined.Image,
                    title = "Sugerir Prints e Imagens",
                    subtitle = "Exibe miniatura do print na barra e salva imagens recentes no histórico",
                    checked = suggestScreenshots && hasScreenshotPermission,
                    onCheckedChange = { checked ->
                        if (checked && !hasScreenshotPermission) {
                            onRequestScreenshotPermission()
                        }
                        onSuggestScreenshotsChange(checked)
                    }
                )

                if (suggestScreenshots && !hasScreenshotPermission) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (hasPartialScreenshotPermission) {
                                "Acesso parcial ativo — toque em Permitir e escolha 'Permitir tudo' para detectar novos prints"
                            } else {
                                "Permissão de imagens necessária para detectar prints"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = LuminaTokens.LuminaAmber,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = onRequestScreenshotPermission,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = LuminaTokens.TesseraPillActiveBg,
                                contentColor = LuminaTokens.LuminaCyan
                            ),
                            border = BorderStroke(1.dp, LuminaTokens.TesseraPillActiveBorder),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Text("Permitir", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }

                TesseraItemDivider(withIconOffset = true)

                TesseraSwitchRow(
                    icon = Icons.Outlined.KeyboardDoubleArrowUp,
                    title = "Acento Rápido por Deslize",
                    subtitle = "Deslize para cima na tecla para inserir acentos (c ➔ ç, e ➔ é)",
                    checked = flickAccents,
                    onCheckedChange = onFlickAccentsChange
                )
                TesseraItemDivider(withIconOffset = true)

                TesseraSwitchRow(
                    icon = Icons.Outlined.KeyboardHide,
                    title = "Deslizar para Baixo para Fechar",
                    subtitle = "Gesto rápido para baixo recolhe o teclado imediatamente",
                    checked = swipeDownHide,
                    onCheckedChange = onSwipeDownHideChange
                )
                TesseraItemDivider(withIconOffset = true)

                TesseraSwitchRow(
                    icon = Icons.Outlined.Undo,
                    title = "Desfazer ao Apagar Palavras",
                    subtitle = "Mostra opção para restaurar trechos apagados ao deslizar o Backspace",
                    checked = undoDelete,
                    onCheckedChange = onUndoDeleteChange
                )
            }
        }

        // CATEGORIA 4: SOM & VIBRAÇÃO
        Column(modifier = Modifier.fillMaxWidth()) {
            TesseraSectionHeader(title = "SOM & VIBRAÇÃO")
            TesseraGroupCard {
                TesseraSwitchRow(
                    icon = Icons.Outlined.Vibration,
                    title = "Vibração ao Tocar",
                    subtitle = "Pulso tátil leve e imediato a cada tecla pressionada",
                    checked = hapticFeedback,
                    onCheckedChange = onHapticFeedbackChange
                )
                TesseraItemDivider(withIconOffset = true)

                TesseraSwitchRow(
                    icon = Icons.Outlined.VolumeUp,
                    title = "Som das Teclas",
                    subtitle = "Perfis sonoros leves de digitação em tempo real",
                    checked = soundFeedback,
                    onCheckedChange = onSoundFeedbackChange
                )

                if (soundFeedback || hapticFeedback) {
                    TesseraItemDivider(withIconOffset = false)
                    Box(modifier = Modifier.padding(16.dp)) {
                        AcousticHarmonicDeck(
                            currentProfile = soundProfile,
                            onProfileSelected = onSoundProfileChange,
                            hapticDurationMs = hapticDurationMs,
                            onHapticDurationChange = onHapticDurationChange
                        )
                    }
                }

                if (!hasMicPermission) {
                    TesseraItemDivider(withIconOffset = false)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Digitação por Voz",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = LuminaTokens.TextPureLight
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "Permissão de microfone necessária para ditado de voz",
                                style = MaterialTheme.typography.bodySmall,
                                color = LuminaTokens.TextMutedSecondary
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Button(
                            onClick = onRequestMicPermission,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = LuminaTokens.TesseraPillActiveBg,
                                contentColor = LuminaTokens.LuminaCyan
                            ),
                            border = BorderStroke(1.dp, LuminaTokens.TesseraPillActiveBorder),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Permitir", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }
}

private data class ThemeSwatchInfo(
    val id: String,
    val title: String,
    val subtitle: String,
    val bgColor: Color,
    val keyColor: Color,
    val accentColor: Color
)

@Composable
fun TabAppearanceContent(
    keyboardTheme: String,
    onThemeChange: (String) -> Unit,
    keyShape: String,
    onKeyShapeChange: (String) -> Unit,
    glideTrailStyle: String,
    onGlideTrailStyleChange: (String) -> Unit,
    keyboardScale: Float,
    onScaleChange: (Float) -> Unit,
    popupStyle: String,
    onPopupStyleChange: (String) -> Unit,
    numberRow: Boolean = false,
    keyHints: Boolean = true,
    abnt2Layout: Boolean = false,
    showPeriodKey: Boolean = true
) {
    val themeSwatches = remember {
        listOf(
            ThemeSwatchInfo("Dark", "Obsidian Dark", "Escuro Padrão", Color(0xFF0E0E12), Color(0xFF1B1B22), Color(0xFF38BDF8)),
            ThemeSwatchInfo("Light", "Journal Light", "Claro Quente", Color(0xFFF3EFE6), Color(0xFFFFFFFF), Color(0xFF0284C7)),
            ThemeSwatchInfo("Amoled", "Pure AMOLED", "Preto Absoluto", Color(0xFF000000), Color(0xFF121215), Color(0xFF38BDF8)),
            ThemeSwatchInfo("Cyberpunk", "Cyberpunk", "Neon", Color(0xFF090614), Color(0xFF150E2A), Color(0xFF00F0FF)),
            ThemeSwatchInfo("Nord", "Nord Frost", "Azul Polar", Color(0xFF242933), Color(0xFF2E3440), Color(0xFF88C0D0)),
            ThemeSwatchInfo("Monet", "Material You", "Cores do Sistema", Color(0xFF191C1E), Color(0xFF23272B), Color(0xFFA8C7FA)),
            ThemeSwatchInfo("Incognito", "Stealth 🕵", "Modo Anônimo", Color(0xFF0D0B12), Color(0xFF171321), Color(0xFFA855F7))
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .padding(horizontal = 18.dp)
            .padding(top = 8.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        TabHeader(
            title = "Aparência",
            subtitle = "Cores, formato das teclas e tamanho ideal para suas mãos"
        )

        KeyboardLivePreview(
            themeName = keyboardTheme,
            keyShape = keyShape,
            keyHints = keyHints,
            numberRow = numberRow,
            abnt2Layout = abnt2Layout,
            showPeriodKey = showPeriodKey,
            scale = keyboardScale.coerceIn(0.85f, 1.25f),
            modifier = Modifier.fillMaxWidth()
        )

        // PALETA E TEMA (Cards com Swatches Visuais)
        Column(modifier = Modifier.fillMaxWidth()) {
            TesseraSectionHeader(title = "PALETA & TEMA VISUAL")
            TesseraGroupCard {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    themeSwatches.chunked(2).forEach { rowThemes ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            rowThemes.forEach { swatch ->
                                val isSelected = keyboardTheme == swatch.id
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(
                                            if (isSelected) LuminaTokens.TesseraPillActiveBg else LuminaTokens.TesseraPillTrackBg
                                        )
                                        .border(
                                            width = if (isSelected) 1.5.dp else 1.dp,
                                            color = if (isSelected) LuminaTokens.LuminaCyan else LuminaTokens.TesseraCardBorder,
                                            shape = RoundedCornerShape(16.dp)
                                        )
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null
                                        ) { onThemeChange(swatch.id) }
                                        .padding(12.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        // Mini amostra da paleta (Fundo + Tecla + Ponto de Destaque)
                                        Box(
                                            modifier = Modifier
                                                .size(34.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(swatch.bgColor)
                                                .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(10.dp)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(18.dp)
                                                    .clip(RoundedCornerShape(5.dp))
                                                    .background(swatch.keyColor)
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .padding(3.dp)
                                                    .size(6.dp)
                                                    .clip(CircleShape)
                                                    .background(swatch.accentColor)
                                            )
                                        }

                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = swatch.title,
                                                style = MaterialTheme.typography.labelLarge.copy(
                                                    fontSize = 13.sp,
                                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold
                                                ),
                                                color = LuminaTokens.TextPureLight,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = swatch.subtitle,
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                                color = if (isSelected) LuminaTokens.LuminaCyan else LuminaTokens.TextMutedSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                            if (rowThemes.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }

        // FORMATO E PROPORÇÕES
        Column(modifier = Modifier.fillMaxWidth()) {
            TesseraSectionHeader(title = "FORMATO, ALTURA & RASTRO")
            TesseraGroupCard {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // 1. Formato das Teclas (Segmented Control)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Formato das Teclas",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = LuminaTokens.TextPureLight
                        )
                        Text(
                            text = "Escolha o estilo visual das teclas:",
                            style = MaterialTheme.typography.bodySmall,
                            color = LuminaTokens.TextMutedSecondary
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        TesseraSegmentedControl(
                            options = listOf(
                                "squircle" to "Suave",
                                "pill" to "Circular",
                                "borderless" to "Sem Bordas"
                            ),
                            selectedValue = keyShape,
                            onValueSelected = onKeyShapeChange
                        )
                    }

                    TesseraItemDivider(withIconOffset = false)

                    // 2. Altura do Teclado
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Altura do Teclado",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = LuminaTokens.TextPureLight
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if ((keyboardScale * 100).toInt() != 100) {
                                    Text(
                                        text = "Padrão",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = LuminaTokens.TextMutedSecondary,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(LuminaTokens.TesseraPillTrackBg)
                                            .clickable { onScaleChange(1.0f) }
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                                Text(
                                    text = "${(keyboardScale * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = LuminaTokens.LuminaCyan
                                )
                            }
                        }
                        Slider(
                            value = keyboardScale.coerceIn(0.85f, 1.25f),
                            onValueChange = { onScaleChange(it.coerceIn(0.85f, 1.25f)) },
                            valueRange = 0.85f..1.25f,
                            steps = 7,
                            colors = SliderDefaults.colors(
                                thumbColor = LuminaTokens.LuminaCyan,
                                activeTrackColor = LuminaTokens.LuminaCyan,
                                inactiveTrackColor = LuminaTokens.TesseraPillTrackBg
                            )
                        )
                    }

                    TesseraItemDivider(withIconOffset = false)

                    // 3. Rastro de Deslize (Glide Trail) com bolinhas de cor
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Cor do Rastro de Deslize (Glide Trail)",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = LuminaTokens.TextPureLight
                        )
                        val trailOptions = listOf(
                            Triple("Theme", "Auto", LuminaTokens.LuminaCyan),
                            Triple("Cyan", "Cyan", Color(0xFF00E5FF)),
                            Triple("Magenta", "Pink", Color(0xFFFF2E93)),
                            Triple("Amber", "Amber", Color(0xFFFFB300)),
                            Triple("White", "Puro", Color(0xFFFFFFFF))
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            trailOptions.forEach { (opt, label, dotColor) ->
                                val isSel = glideTrailStyle == opt
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(
                                            if (isSel) LuminaTokens.TesseraPillActiveBg else LuminaTokens.TesseraPillTrackBg
                                        )
                                        .border(
                                            1.dp,
                                            if (isSel) LuminaTokens.LuminaCyan else LuminaTokens.TesseraCardBorder,
                                            RoundedCornerShape(12.dp)
                                        )
                                        .clickable { onGlideTrailStyleChange(opt) }
                                        .padding(vertical = 10.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(10.dp)
                                                .clip(CircleShape)
                                                .background(dotColor)
                                        )
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontSize = 10.5.sp,
                                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium
                                            ),
                                            color = if (isSel) LuminaTokens.TextPureLight else LuminaTokens.TextMutedSecondary
                                        )
                                    }
                                }
                            }
                        }
                    }

                    TesseraItemDivider(withIconOffset = false)

                    // 4. Estilo dos Popups ao Tocar
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Estilo dos Balões de Tecla (Popup)",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = LuminaTokens.TextPureLight
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PopupStyleOption(
                                title = "Dark Glass",
                                accentColor = Color(0xFF38BDF8),
                                surfaceColor = Color(0xFF1E293B),
                                isSelected = popupStyle == "dark_glass",
                                onClick = { onPopupStyleChange("dark_glass") },
                                modifier = Modifier.weight(1f)
                            )
                            PopupStyleOption(
                                title = "Obsidian",
                                accentColor = Color(0xFF94A3B8),
                                surfaceColor = Color(0xFF0F172A),
                                isSelected = popupStyle == "obsidian",
                                onClick = { onPopupStyleChange("obsidian") },
                                modifier = Modifier.weight(1f)
                            )
                            PopupStyleOption(
                                title = "Neon Cyan",
                                accentColor = Color(0xFF00E5FF),
                                surfaceColor = Color(0xFF0B1E2E),
                                isSelected = popupStyle == "neon_cyan",
                                onClick = { onPopupStyleChange("neon_cyan") },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PopupStyleOption(
                                title = "Emerald",
                                accentColor = Color(0xFF10B981),
                                surfaceColor = Color(0xFF09241B),
                                isSelected = popupStyle == "emerald",
                                onClick = { onPopupStyleChange("emerald") },
                                modifier = Modifier.weight(1f)
                            )
                            PopupStyleOption(
                                title = "Purple",
                                accentColor = Color(0xFFA855F7),
                                surfaceColor = Color(0xFF1E1035),
                                isSelected = popupStyle == "purple",
                                onClick = { onPopupStyleChange("purple") },
                                modifier = Modifier.weight(1f)
                            )
                            PopupStyleOption(
                                title = "Amber",
                                accentColor = Color(0xFFF59E0B),
                                surfaceColor = Color(0xFF29160B),
                                isSelected = popupStyle == "amber",
                                onClick = { onPopupStyleChange("amber") },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TabDictionaryContent(
    snippets: Map<String, String>,
    onAddSnippet: (String, String) -> Unit,
    onRemoveSnippet: (String) -> Unit,
    learnedWords: List<String>,
    onAddWord: (String) -> Unit,
    onRemoveWord: (String) -> Unit,
    onClearWords: () -> Unit,
    adaptiveStatsSummary: String = "",
    onClearAdaptiveLearning: () -> Unit = {}
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .padding(horizontal = 18.dp)
            .padding(top = 8.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        TabHeader(
            title = "Dicionário & Snippets",
            subtitle = "Expansões rápidas de texto (!pix, !email) e vocabulário pessoal"
        )

        SnippetsSection(
            snippets = snippets,
            onAddSnippet = onAddSnippet,
            onRemoveSnippet = onRemoveSnippet
        )

        DictionarySection(
            words = learnedWords,
            onAddWord = onAddWord,
            onRemoveWord = onRemoveWord,
            onClearAll = onClearWords
        )

        if (adaptiveStatsSummary.isNotBlank()) {
            Column(modifier = Modifier.fillMaxWidth()) {
                TesseraSectionHeader(title = "APRENDIZADO ADAPTATIVO LOCAL")
                TesseraGroupCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "O motor aprende suas palavras frequentes, trigramas, offsets de toque e estilo da IA localmente.",
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 18.sp),
                            color = LuminaTokens.TextMutedSecondary
                        )
                        Text(
                            text = adaptiveStatsSummary,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = LuminaTokens.LuminaCyan
                        )
                        OutlinedButton(
                            onClick = onClearAdaptiveLearning,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, LuminaTokens.TesseraCardBorder),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = LuminaTokens.LuminaCrimson),
                            modifier = Modifier.fillMaxWidth().height(40.dp)
                        ) {
                            Text(
                                text = "Limpar Aprendizado Adaptativo",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
                            )
                        }
                    }
                }
            }
        }
    }
}
