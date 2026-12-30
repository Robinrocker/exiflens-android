package local.exiflens.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun Panel(modifier: Modifier = Modifier, accent: Color = Hairline, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier.fillMaxWidth().background(PanelColor, shape).border(1.dp, accent, shape).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

/** 镜头刻度风格的小标题。 */
@Composable
fun Caption(text: String, color: Color = Muted, modifier: Modifier = Modifier) {
    Text(text, modifier, color = color, fontSize = 11.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Medium)
}

@Composable
fun Readout(value: String, label: String, color: Color = Ink, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(value, color = color, fontSize = 24.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, maxLines = 1)
        Caption(label)
    }
}

@Composable
fun Badge(text: String, color: Color) {
    val shape = RoundedCornerShape(4.dp)
    Text(
        text,
        Modifier.background(color.copy(alpha = 0.14f), shape).border(1.dp, color, shape)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        color = color,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
    )
}
