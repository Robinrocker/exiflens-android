package local.exiflens.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import local.exiflens.MainViewModel
import local.exiflens.R
import local.exiflens.Tab

@Composable
fun ExifLensApp(vm: MainViewModel) {
    Scaffold(
        containerColor = Graphite,
        bottomBar = {
            NavigationBar(containerColor = PanelColor) {
                Tab.entries.forEach { tab ->
                    val icon = when (tab) {
                        Tab.STATS -> R.drawable.ic_stats
                        Tab.INSPECT -> R.drawable.ic_inspect
                        Tab.SANITIZE -> R.drawable.ic_shield
                    }
                    NavigationBarItem(
                        selected = vm.tab == tab,
                        onClick = { vm.tab = tab },
                        icon = { Icon(painterResource(icon), contentDescription = null) },
                        label = { Text(tab.title) },
                    )
                }
            }
        },
    ) { padding ->
        // 切换页签时滚动位置归零。
        key(vm.tab) {
            Column(
                Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("EXIFLENS", color = Ink, fontSize = 20.sp, letterSpacing = 4.sp, fontWeight = FontWeight.Black)
                    Spacer(Modifier.weight(1f))
                    if (vm.isNative) Badge("Native EXIF", Cyan) else Badge("Demo Mode", Amber)
                }
                when (vm.tab) {
                    Tab.STATS -> StatsScreen(vm)
                    Tab.INSPECT -> InspectorScreen(vm)
                    Tab.SANITIZE -> SanitizeScreen(vm)
                }
            }
        }
    }
}
