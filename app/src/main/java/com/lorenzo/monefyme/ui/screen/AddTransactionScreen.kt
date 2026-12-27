package com.lorenzo.monefyme.ui.screen

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Backspace
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Diversity3
import androidx.compose.material.icons.outlined.LocalAtm
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.WorkOutline
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lorenzo.monefyme.data.model.CategoryItem
import com.lorenzo.monefyme.domain.TransactionType
import com.lorenzo.monefyme.ui.category.DefaultCategories
import com.lorenzo.monefyme.ui.category.resolveColor
import com.lorenzo.monefyme.ui.category.resolveIcon
import com.lorenzo.monefyme.ui.component.AddCategoryDialog
import com.lorenzo.monefyme.ui.component.DatePickerModal
import com.lorenzo.monefyme.ui.util.currencyAnnotatedString
import com.lorenzo.monefyme.ui.util.formatDate
import com.lorenzo.monefyme.ui.viewmodel.MainViewModel
import java.math.BigDecimal
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val headerDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.getDefault())

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddTransactionScreen(
    viewModel: MainViewModel,
    type: TransactionType,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val today = remember { LocalDate.now() }
    // The picker lists only the categories of this screen's transaction type: expenses on the
    // "New expense" screen, incomes (Deposits, Salary, Savings, …) on the "New income" one.
    val pickerCategoriesSource = if (type == TransactionType.INCOME) {
        viewModel.incomePickerCategories
    } else {
        viewModel.expensePickerCategories
    }
    val pickerCategories by pickerCategoriesSource.collectAsStateWithLifecycle()
    var amountText by rememberSaveable { mutableStateOf("0") }
    var note by rememberSaveable { mutableStateOf("") }
    var showCategoryPicker by rememberSaveable { mutableStateOf(false) }
    var showAddCategoryDialog by rememberSaveable { mutableStateOf(false) }
    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    var firstOperand by rememberSaveable { mutableStateOf<BigDecimal?>(null) }
    var pendingOperator by rememberSaveable { mutableStateOf<Char?>(null) }
    var startNewNumber by rememberSaveable { mutableStateOf(true) }
    var amountFlashError by remember { mutableStateOf(false) }
    val amountDisplayColor by animateColorAsState(
        targetValue = if (amountFlashError) Color(0xFFE53935) else Color.White,
        animationSpec = tween(durationMillis = 100),
        label = "amountFlash",
    )
    LaunchedEffect(amountFlashError) {
        if (amountFlashError) {
            delay(300L)
            amountFlashError = false
        }
    }
    val screenTitle = if (type == TransactionType.EXPENSE) "New expense" else "New income"
    var todayToUse by rememberSaveable { mutableStateOf(today) }

    // Category preselected when this screen was opened by clicking a pie chart category icon slot
    // (MainViewModel.requestAddExpense). Consumed once so a later open starts without a category;
    // rememberSaveable keeps the preselection across configuration changes.
    var preselectedCategory by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        viewModel.consumeAddExpenseCategoryRequest()?.let { preselectedCategory = it }
    }

    // The calculator's category button validates the amount first; [then] only runs when the amount
    // is a positive number, otherwise the amount flashes red.
    val withValidAmount: (() -> Unit) -> Unit = { then ->
        val normalizedAmount = amountText.removeSuffix(".").removePrefix("-")
        val amountValue = normalizedAmount.toBigDecimalOrNull()
        if (amountValue == null || amountValue.compareTo(BigDecimal.ZERO) == 0) {
            amountFlashError = true
        } else {
            then()
        }
    }

    val persistTransaction: (String) -> Unit = { category ->
        scope.launch {
            val normalizedAmount = amountText.removeSuffix(".").removePrefix("-")
            val success = viewModel.saveTransaction(
                transactionId = null,
                dateText = formatDate(todayToUse),
                amountText = normalizedAmount,
                type = type,
                categoryName = category,
                description = note.trim(),
                account = "Cash",
            )
            if (success) {
                onBack()
            }
        }
    }

    val persistCategory: suspend (String, String, Int) -> Boolean = { displayName, iconName, colorArgb ->
        // A category added from this screen belongs to the screen's transaction type, so it
        // shows up in this picker again right away.
        val success = viewModel.saveCategory(displayName, iconName, colorArgb, type)
        if (success) showAddCategoryDialog = false
        success
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFFEAF8F2)),
    ) {
        TopAppBar(
            title = { Text(screenTitle) },
            navigationIcon = {
                IconButton(
                    onClick = {
                        if (showCategoryPicker) {
                            showCategoryPicker = false
                        } else {
                            onBack()
                        }
                    },
                ) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color(0xFF74C792),
                titleContentColor = Color.White,
                navigationIconContentColor = Color.White,
                actionIconContentColor = Color.White,
            ),
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp)
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                ) {
                    showDatePicker = true
                },
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Outlined.CalendarMonth,
                contentDescription = "Select date",
                tint = Color(0xFF5F6768),
            )
            Text(
                text = todayToUse.format(headerDateFormatter),
                modifier = Modifier.padding(start = 6.dp),
                style = MaterialTheme.typography.bodyLarge,
                color = Color(0xFF2D3336),
            )
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 34.dp, bottom = 5.dp, start = 18.dp, end = 18.dp),
            shape = RoundedCornerShape(6.dp),
            color = Color(0xFF79C896),
            shadowElevation = 6.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(90.dp)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.padding(end = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.LocalAtm,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(42.dp),
                    )
                    Text(
                        text = "EUR",
                        color = Color(0xFF2F5E4B),
                        style = MaterialTheme.typography.titleLarge,
                    )
                }
                VerticalDivider(
                    modifier = Modifier
                        .height(74.dp)
                        .padding(end = 14.dp),
                    color = Color.White.copy(alpha = 0.9f),
                )
                Text(
                    text = currencyAnnotatedString(text = amountText, baseFontSize = 58.sp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("amount_input"),
                    color = amountDisplayColor,
                    fontSize = 58.sp,
                    fontWeight = FontWeight.Normal,
                    textAlign = TextAlign.Center,
                )
                IconButton(
                    onClick = {
                        amountText = when {
                            amountText.length <= 1 -> "0"
                            else -> amountText.dropLast(1)
                        }
                        startNewNumber = amountText == "0"
                    },
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Backspace,
                        contentDescription = "Backspace",
                        tint = Color.White,
                        modifier = Modifier.size(28.dp),
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 20.dp, bottom = 45.dp, start = 20.dp, end = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.WorkOutline, contentDescription = null, tint = Color(0xFF7DC8A5))
            TextField(
                value = note,
                onValueChange = { note = it },
                placeholder = { Text("Note", color = Color(0xFF95A2A3)) },
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 8.dp),
                singleLine = true,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color(0xFFA4B0B1),
                    unfocusedIndicatorColor = Color(0xFFA4B0B1),
                    focusedTextColor = Color(0xFF2D3336),
                    unfocusedTextColor = Color(0xFF2D3336),
                ),
            )
        }

        val chosenCategory = preselectedCategory
        if (chosenCategory != null && !showCategoryPicker) {
            // The pie chart icon slot already chose the category: show it above the pad, whose
            // bottom button adds the transaction with this category instead of opening the picker.
            Text(
                text = "Category: $chosenCategory",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = Color(0xFF2D3336),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, start = 20.dp, end = 20.dp)
                    .testTag("add_transaction_selected_category"),
            )
        }

        if (showCategoryPicker) {
            CategoryPicker(
                categories = pickerCategories,
                onCategorySelected = persistTransaction,
                onAddCategory = { showAddCategoryDialog = true },
                modifier = Modifier
                    .weight(1f)
                    .padding(top = 12.dp),
            )
        } else {
            CalculatorPad(
                modifier = Modifier
                    .weight(1f)
                    .padding(top = 16.dp),
                chosenCategory = chosenCategory,
                onKeyPress = { key ->
                    val current = amountText
                    when (key) {
                        in '0'..'9' -> {
                            amountText = if (startNewNumber || current == "0") {
                                key.toString()
                            } else {
                                current + key
                            }
                            startNewNumber = false
                        }

                        '.' -> {
                            if (startNewNumber) {
                                amountText = "0."
                                startNewNumber = false
                            } else if (!current.contains('.')) {
                                amountText = "$current."
                            }
                        }

                        '+', '-', '*', '/' -> {
                            val operand = current.toBigDecimalOrNull()
                            if (operand != null) {
                                firstOperand = if (firstOperand != null && pendingOperator != null && !startNewNumber) {
                                    applyOperator(firstOperand!!, operand, pendingOperator!!)
                                } else {
                                    operand
                                }
                                pendingOperator = key
                                startNewNumber = true
                                amountText = firstOperand?.stripTrailingZeros()?.toPlainString() ?: amountText
                            }
                        }

                        '=' -> {
                            val operand = current.toBigDecimalOrNull()
                            if (operand != null && firstOperand != null && pendingOperator != null) {
                                val result = applyOperator(firstOperand!!, operand, pendingOperator!!)
                                amountText = result.stripTrailingZeros().toPlainString()
                                firstOperand = null
                                pendingOperator = null
                                startNewNumber = true
                            }
                        }
                    }
                },
                onChooseCategory = {
                    withValidAmount {
                        showCategoryPicker = true
                    }
                },
                onConfirmCategory = {
                    // The category came from the clicked pie chart icon slot: add the expense with it.
                    withValidAmount {
                        chosenCategory?.let { persistTransaction(it) }
                    }
                },
            )
        }

        if (showAddCategoryDialog) {
            AddCategoryDialog(
                onDismiss = { showAddCategoryDialog = false },
                onSave = persistCategory,
            )
        }

        if (showDatePicker) {
            DatePickerModal(
                currentDate = todayToUse,
                onDateSelected = { newDate ->
                    todayToUse = newDate
                    showDatePicker = false
                },
                onDismiss = { showDatePicker = false },
            )
        }
    }
}

@Composable
private fun CalculatorPad(
    modifier: Modifier = Modifier,
    // Category the pie chart icon slot preselected; when set, the bottom button adds the
    // transaction with this category instead of opening the category picker.
    chosenCategory: String? = null,
    onKeyPress: (Char) -> Unit,
    onChooseCategory: () -> Unit,
    onConfirmCategory: () -> Unit = onChooseCategory,
) {
    val keyRows = listOf(
        listOf('1', '2', '3', '+'),
        listOf('4', '5', '6', '-'),
        listOf('7', '8', '9', '*'),
        listOf('.', '0', '=', '/'),
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
    ) {
        keyRows.forEach { row ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                row.forEach { key ->
                    OutlinedButton(
                        onClick = { onKeyPress(key) },
                        modifier = Modifier
                            .weight(1f)
                            .height(74.dp),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.5.dp, Color(0xFF74C792)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = Color(0xFFEAF8F2),
                            contentColor = Color(0xFF4B5558),
                        ),
                    ) {
                        Text(
                            text = if (key == '*') "×" else if (key == '/') "÷" else key.toString(),
                            fontSize = 36.sp,
                            fontWeight = FontWeight.Normal,
                        )
                    }
                }
            }
        }

        val preselected = chosenCategory != null
        OutlinedButton(
            onClick = { if (preselected) onConfirmCategory() else onChooseCategory() },
            modifier = Modifier
                .testTag(if (preselected) "add_transaction_confirm_button" else "add_transaction_choose_category_button")
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(top = 8.dp, bottom = 8.dp)
                .height(74.dp),
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(1.5.dp, Color(0xFF74C792)),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = Color(0xFFEAF8F2),
                contentColor = Color(0xFF4B5558),
            ),
        ) {
            Text(
                text = if (preselected) "ADD \"$chosenCategory\"" else "CHOOSE CATEGORY",
                fontSize = 18.sp,
                fontWeight = FontWeight.Normal,
            )
        }
    }
}

@Composable
private fun CategoryPicker(
    categories: List<CategoryItem>,
    onCategorySelected: (String) -> Unit,
    onAddCategory: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .navigationBarsPadding(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(categories, key = { it.displayName }) { category ->
            val categoryColor = category.resolveColor()
            OutlinedButton(
                onClick = { onCategorySelected(category.displayName) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(102.dp),
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = Color(0xFFEAF8F2),
                    contentColor = categoryColor,
                ),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        category.resolveIcon(),
                        contentDescription = null,
                        modifier = Modifier.size(28.dp),
                    )
                    Text(
                        text = category.displayName,
                        modifier = Modifier.padding(top = 6.dp),
                        fontSize = 16.sp,
                        textAlign = TextAlign.Center,
                        color = categoryColor,
                    )
                }
            }
        }
        item {
            OutlinedButton(
                onClick = onAddCategory,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(102.dp),
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = Color(0xFFEAF8F2),
                    contentColor = DefaultCategories.fallbackColor,
                ),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Outlined.AddCircleOutline,
                        contentDescription = null,
                        modifier = Modifier.size(28.dp),
                    )
                    Text(
                        text = "ADD",
                        modifier = Modifier.padding(top = 6.dp),
                        fontSize = 16.sp,
                        textAlign = TextAlign.Center,
                        color = DefaultCategories.fallbackColor,
                    )
                }
            }
        }
    }
}

private fun applyOperator(left: BigDecimal, right: BigDecimal, op: Char): BigDecimal {
    return when (op) {
        '+' -> left + right
        '-' -> left - right
        '*' -> left * right
        '/' -> if (right.compareTo(BigDecimal.ZERO) == 0) left else left.divide(right, 2, java.math.RoundingMode.HALF_UP)
        else -> right
    }
}
