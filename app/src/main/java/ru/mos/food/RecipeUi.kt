package ru.mos.food

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val Forest = Color(0xFF285943)
internal val Cream = Color(0xFFFAF7F1)
internal val Sage = Color(0xFFE5EBDD)
internal val Clay = Color(0xFFA64832)
internal val Muted = Color(0xFF59655A)
internal val PhotoRadius = 16.dp
internal val PhotoShape = RoundedCornerShape(PhotoRadius)

@Composable
internal fun DishCard(
    title: String, meta: String, subtitle: String, onOpen: () -> Unit,
    photo: @Composable () -> Unit
) {
    Card(onClick = onOpen, modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
        photo()
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(meta, color = Clay, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text(title, fontSize = 25.sp, lineHeight = 30.sp)
            Text(subtitle, color = Muted, fontSize = 15.sp)
        }
    }
}

@Composable
internal fun IngredientRow(name: String, amount: String = "") {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(name, Modifier.weight(1f))
        if (amount.isNotEmpty()) Text(amount, color = Muted)
    }
    HorizontalDivider(color = Color(0xFFDBDFD4))
}

@Composable
private fun MainAction(label: String, onClick: () -> Unit) {
    Button(onClick, Modifier.fillMaxWidth().padding(vertical = 12.dp).heightIn(min = 52.dp),
        shape = PhotoShape) {
        Text(label, fontSize = 17.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
internal fun CookingFlow(
    title: String, steps: List<String>, onFinish: () -> Unit,
    stepTitles: List<String> = emptyList(), hints: List<String> = emptyList(),
    content: @Composable ColumnScope.() -> Unit
) {
    var step by rememberSaveable(title) { mutableIntStateOf(-1) }
    Column(Modifier.fillMaxSize()) {
        if (step !in steps.indices) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
            if (steps.isNotEmpty()) MainAction("Начать готовить") { step = 0 }
        } else {
            BackHandler { step-- }
            TextButton(onClick = { step-- }) { Text(if (step == 0) "‹   К рецепту" else "‹   Назад") }
            key(step) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(26.dp)) {
                    Text(title, fontSize = 20.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        steps.indices.forEach { index ->
                            Box(Modifier.weight(1f).height(5.dp)
                                .background(if (index <= step) Forest else Sage, PhotoShape))
                        }
                    }
                    Text("ШАГ ${step + 1} ИЗ ${steps.size}", color = Clay, fontWeight = FontWeight.Bold)
                    stepTitles.getOrNull(step)?.let { Heading(it) }
                    Text(steps[step], fontSize = 20.sp, lineHeight = 29.sp)
                    hints.getOrNull(step)?.let {
                        Text(it, Modifier.fillMaxWidth().background(Sage, PhotoShape).padding(16.dp),
                            color = Forest, fontWeight = FontWeight.Bold)
                    }
                }
            }
            if (step == steps.lastIndex) MainAction("Завершить", onFinish)
            else MainAction("Далее") { step++ }
        }
    }
}
