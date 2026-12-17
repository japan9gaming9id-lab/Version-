package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.model.CommissionRateType
import com.example.data.model.TestDepartment
import com.example.domain.MoneyUtils
import com.example.ui.theme.JetBrainsMono
import com.example.ui.theme.MedicoAmberTertiary
import com.example.ui.theme.MedicoEmerald
import com.example.ui.theme.str

/**
 * Dense Material 3 outlined text field sized cleanly to 44.dp (with no clipping)
 * and 14.sp text for compact test rows, patient header inputs, and received totals.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DenseOutlinedTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    enabled: Boolean = true,
    isError: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    fontFamily: FontFamily? = null,
    height: Dp = 44.dp
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val colors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = MaterialTheme.colorScheme.surface,
        unfocusedContainerColor = MaterialTheme.colorScheme.surface,
        disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    )
    val textColor = if (enabled) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
    }

    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        singleLine = true,
        textStyle = TextStyle(
            color = textColor,
            fontSize = 14.sp,
            lineHeight = 16.sp,
            fontFamily = fontFamily ?: MaterialTheme.typography.bodyMedium.fontFamily,
            fontWeight = FontWeight.Medium
        ),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        interactionSource = interactionSource,
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        modifier = modifier.height(height)
    ) { innerTextField ->
        OutlinedTextFieldDefaults.DecorationBox(
            value = value,
            visualTransformation = VisualTransformation.None,
            innerTextField = innerTextField,
            placeholder = placeholder?.let { hint ->
                {
                    Text(
                        text = hint,
                        fontSize = 12.sp,
                        lineHeight = 14.sp,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Clip,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                    )
                }
            },
            label = {
                Text(
                    text = label,
                    fontSize = 11.sp,
                    lineHeight = 12.sp,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            },
            singleLine = true,
            enabled = enabled,
            isError = isError,
            interactionSource = interactionSource,
            colors = colors,
            contentPadding = PaddingValues(horizontal = 7.dp, vertical = 4.dp),
            container = {
                OutlinedTextFieldDefaults.Container(
                    enabled = enabled,
                    isError = isError,
                    interactionSource = interactionSource,
                    colors = colors,
                    shape = RoundedCornerShape(8.dp),
                    focusedBorderThickness = if (isFocused) 1.5.dp else 1.dp,
                    unfocusedBorderThickness = 1.dp
                )
            }
        )
    }
}

/**
 * Single compact tag for a test line (USG / PATH / X-Ray).
 */
@Composable
fun CompactDepartmentTag(
    department: TestDepartment,
    modifier: Modifier = Modifier
) {
    val bg = when (department) {
        TestDepartment.USG -> MaterialTheme.colorScheme.primaryContainer
        TestDepartment.PATHOLOGY -> MaterialTheme.colorScheme.secondaryContainer
        TestDepartment.XRAY -> MaterialTheme.colorScheme.tertiaryContainer
    }
    val fg = when (department) {
        TestDepartment.USG -> MaterialTheme.colorScheme.onPrimaryContainer
        TestDepartment.PATHOLOGY -> MaterialTheme.colorScheme.onSecondaryContainer
        TestDepartment.XRAY -> MaterialTheme.colorScheme.onTertiaryContainer
    }
    val label = when (department) {
        TestDepartment.USG -> str(R.string.scan_source_page_usg)
        TestDepartment.PATHOLOGY -> str(R.string.scan_source_page_path)
        TestDepartment.XRAY -> str(R.string.dept_xray)
    }
    Surface(
        shape = RoundedCornerShape(5.dp),
        color = bg,
        modifier = modifier
    ) {
        Text(
            text = label,
            fontSize = 10.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.Bold,
            color = fg,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
        )
    }
}

/**
 * Compact single segmented ₹ / % toggle switch with a 48.dp+ touch target.
 * Tapping the left half selects ₹, right half selects %, and semantic click toggles.
 */
@Composable
fun CompactCommissionUnitSwitch(
    selectedType: CommissionRateType,
    enabled: Boolean,
    onSelectType: (CommissionRateType) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeType = if (selectedType == CommissionRateType.PERCENT) {
        CommissionRateType.PERCENT
    } else {
        CommissionRateType.FIXED
    }
    val toggleCd = str(R.string.comm_unit_toggle_cd)
    val currentOnSelect by rememberUpdatedState(onSelectType)
    val shape = RoundedCornerShape(8.dp)

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .heightIn(min = 48.dp)
            .widthIn(min = 50.dp)
            .semantics(mergeDescendants = true) { contentDescription = toggleCd }
            .clickable(
                enabled = enabled,
                role = Role.Switch
            ) {
                val next = if (activeType == CommissionRateType.FIXED) {
                    CommissionRateType.PERCENT
                } else {
                    CommissionRateType.FIXED
                }
                onSelectType(next)
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset ->
                    val next = if (offset.x < size.width / 2f) {
                        CommissionRateType.FIXED
                    } else {
                        CommissionRateType.PERCENT
                    }
                    currentOnSelect(next)
                }
            }
    ) {
        Surface(
            shape = shape,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(
                width = 1.dp,
                color = if (enabled) MaterialTheme.colorScheme.outlineVariant
                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
            ),
            modifier = Modifier
                .width(50.dp)
                .height(34.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth()) {
                val isFixed = activeType == CommissionRateType.FIXED
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(topStart = 7.dp, bottomStart = 7.dp))
                        .background(
                            when {
                                !enabled -> Color.Transparent
                                isFixed -> MaterialTheme.colorScheme.primaryContainer
                                else -> Color.Transparent
                            }
                        )
                ) {
                    Text(
                        text = "₹",
                        fontSize = 12.sp,
                        fontFamily = JetBrainsMono,
                        fontWeight = if (isFixed) FontWeight.Bold else FontWeight.Medium,
                        color = when {
                            !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                            isFixed -> MaterialTheme.colorScheme.onPrimaryContainer
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(topEnd = 7.dp, bottomEnd = 7.dp))
                        .background(
                            when {
                                !enabled -> Color.Transparent
                                !isFixed -> MaterialTheme.colorScheme.primaryContainer
                                else -> Color.Transparent
                            }
                        )
                ) {
                    Text(
                        text = "%",
                        fontSize = 12.sp,
                        fontFamily = JetBrainsMono,
                        fontWeight = if (!isFixed) FontWeight.Bold else FontWeight.Medium,
                        color = when {
                            !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                            !isFixed -> MaterialTheme.colorScheme.onPrimaryContainer
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }
        }
    }
}

/**
 * Shared compact one-line test row used in Scan Review, New Entry, and Edit Entry:
 * [Tag] [Name...] | [Price 72.dp] | [Comm 72.dp] | [₹/%] | [X] | optional [⋮]
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CompactTestLineRow(
    department: TestDepartment,
    testName: String,
    priceText: String,
    onPriceTextChange: (String) -> Unit,
    commText: String,
    onCommTextChange: (String) -> Unit,
    commUnit: CommissionRateType,
    onCommUnitChange: (CommissionRateType) -> Unit,
    autoCommissionPaise: Long,
    effectiveCommissionPaise: Long,
    isSelfDoctor: Boolean,
    isManualCommissionActive: Boolean,
    commErrorText: String?,
    onRemove: () -> Unit,
    priceTestTag: String,
    commTestTag: String,
    unitTestTag: String,
    errorTestTag: String,
    modifier: Modifier = Modifier,
    tagTestTag: String? = null,
    onNameClick: (() -> Unit)? = null,
    isAddedInPreview: Boolean = false,
    addedTagTestTag: String? = null,
    isPriceLocked: Boolean = false,
    isAlreadyEntered: Boolean = false,
    alreadyEnteredTestTag: String? = null,
    listPricePaise: Long? = null,
    entryPricePaise: Long? = null,
    canMoveTest: Boolean = false,
    onMoveTest: (() -> Unit)? = null,
    moveTestTag: String? = null,
    canResetCommissionToAuto: Boolean = false,
    onResetCommissionToAuto: (() -> Unit)? = null,
    resetTestTag: String? = null,
    containerColor: Color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val showOverflowMenu = (canMoveTest && onMoveTest != null) ||
        (canResetCommissionToAuto && onResetCommissionToAuto != null)
    val showManualDiffLine = !isSelfDoctor &&
        isManualCommissionActive &&
        effectiveCommissionPaise != autoCommissionPaise
    val showAdjustedHint = listPricePaise != null &&
        entryPricePaise != null &&
        listPricePaise != entryPricePaise
    val hasStatusChips = isAddedInPreview || isPriceLocked || isAlreadyEntered || showAdjustedHint
    val commPlaceholder = if (isSelfDoctor) {
        "0"
    } else {
        MoneyUtils.paiseToEditableRupees(autoCommissionPaise)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(color = containerColor, shape = RoundedCornerShape(8.dp))
            .padding(start = 6.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val minRowWidth = if (showOverflowMenu) 392.dp else 344.dp
            val rowWidth = maxOf(maxWidth, minRowWidth)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.width(rowWidth),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .widthIn(min = 84.dp)
                            .heightIn(min = 44.dp)
                            .then(
                                if (onNameClick != null) Modifier.clickable(onClick = onNameClick)
                                else Modifier
                            )
                            .padding(end = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        CompactDepartmentTag(
                            department = department,
                            modifier = if (tagTestTag != null) Modifier.testTag(tagTestTag) else Modifier
                        )
                        Text(
                            text = testName,
                            fontSize = 13.sp,
                            lineHeight = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    DenseOutlinedTextField(
                        value = priceText,
                        onValueChange = onPriceTextChange,
                        label = str(R.string.price_short_label),
                        keyboardType = KeyboardType.Decimal,
                        fontFamily = JetBrainsMono,
                        modifier = Modifier
                            .width(72.dp)
                            .testTag(priceTestTag)
                    )

                    DenseOutlinedTextField(
                        value = if (isSelfDoctor) "" else commText,
                        onValueChange = onCommTextChange,
                        label = str(R.string.comm_short_label),
                        placeholder = commPlaceholder,
                        enabled = !isSelfDoctor,
                        isError = commErrorText != null,
                        keyboardType = KeyboardType.Decimal,
                        fontFamily = JetBrainsMono,
                        modifier = Modifier
                            .width(72.dp)
                            .testTag(commTestTag)
                    )

                    CompactCommissionUnitSwitch(
                        selectedType = commUnit,
                        enabled = !isSelfDoctor,
                        onSelectType = onCommUnitChange,
                        modifier = Modifier.testTag(unitTestTag)
                    )

                    IconButton(onClick = onRemove) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = str(R.string.scan_preview_remove_test_cd),
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    if (showOverflowMenu) {
                        Box {
                            IconButton(onClick = { menuExpanded = true }) {
                                Icon(
                                    imageVector = Icons.Outlined.MoreVert,
                                    contentDescription = str(R.string.scan_more_actions_cd),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            DropdownMenu(
                                expanded = menuExpanded,
                                onDismissRequest = { menuExpanded = false }
                            ) {
                                if (canMoveTest && onMoveTest != null) {
                                    DropdownMenuItem(
                                        text = { Text(str(R.string.scan_move_test_to)) },
                                        onClick = {
                                            menuExpanded = false
                                            onMoveTest()
                                        },
                                        modifier = if (moveTestTag != null) Modifier.testTag(moveTestTag) else Modifier
                                    )
                                }
                                if (canResetCommissionToAuto && onResetCommissionToAuto != null) {
                                    DropdownMenuItem(
                                        text = { Text(str(R.string.reset_to_auto)) },
                                        onClick = {
                                            menuExpanded = false
                                            onResetCommissionToAuto()
                                        },
                                        modifier = if (resetTestTag != null) Modifier.testTag(resetTestTag) else Modifier
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showManualDiffLine) {
            Text(
                text = str(
                    R.string.comm_diff_auto_fmt,
                    MoneyUtils.formatPaise(effectiveCommissionPaise),
                    MoneyUtils.formatPaise(autoCommissionPaise)
                ),
                fontSize = 11.sp,
                lineHeight = 13.sp,
                fontFamily = JetBrainsMono,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 2.dp, bottom = 2.dp)
            )
        }

        if (hasStatusChips) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.padding(start = 2.dp, bottom = 2.dp)
            ) {
                if (isAddedInPreview) {
                    CompactInlineBadge(
                        text = str(R.string.scan_preview_added_tag),
                        bg = MedicoEmerald.copy(alpha = 0.16f),
                        fg = MedicoEmerald,
                        modifier = if (addedTagTestTag != null) Modifier.testTag(addedTagTestTag) else Modifier
                    )
                }
                if (isPriceLocked) {
                    CompactInlineBadge(
                        text = str(R.string.price_locked_tag),
                        bg = MaterialTheme.colorScheme.primaryContainer,
                        fg = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
                if (isAlreadyEntered) {
                    CompactInlineBadge(
                        text = str(R.string.scan_badge_already_entered),
                        bg = MedicoAmberTertiary.copy(alpha = 0.2f),
                        fg = MedicoAmberTertiary,
                        modifier = if (alreadyEnteredTestTag != null) Modifier.testTag(alreadyEnteredTestTag) else Modifier
                    )
                }
                if (showAdjustedHint && listPricePaise != null && entryPricePaise != null) {
                    Text(
                        text = "${MoneyUtils.formatPaise(listPricePaise)} -> ${MoneyUtils.formatPaise(entryPricePaise)}",
                        fontSize = 10.sp,
                        lineHeight = 12.sp,
                        fontFamily = JetBrainsMono,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                }
            }
        }

        if (commErrorText != null) {
            Text(
                text = commErrorText,
                fontSize = 11.sp,
                lineHeight = 13.sp,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier
                    .padding(start = 2.dp, bottom = 2.dp)
                    .testTag(errorTestTag)
            )
        }
    }
}

@Composable
fun CompactInlineBadge(
    text: String,
    bg: Color,
    fg: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(4.dp),
        color = bg,
        modifier = modifier
    ) {
        Text(
            text = text,
            fontSize = 10.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.Bold,
            color = fg,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
        )
    }
}
