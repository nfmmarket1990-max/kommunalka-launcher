package com.kommunalka.launcher
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.Text

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class SettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setDecorFitsSystemWindows(false)
        window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
        setContent { LauncherTheme(this) { SettingsHub { finish() } } }
    }
}

@Composable
private fun Tile(title: String, modifier: Modifier = Modifier, body: @Composable ColumnScope.() -> Unit) {
    Glass(modifier, radius = 30.dp, panel = true) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, fontSize = 20.sp, fontFamily = Barlow, color = Color.White)
            body()
        }
    }
}

@Composable
private fun Toggle(label: String, value: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = Color.White, fontSize = 14.sp)
        Switch(checked = value, onCheckedChange = change)
    }
}

@Composable
private fun Adjust(label: String, value: Float, range: ClosedFloatingPointRange<Float>, change: (Float) -> Unit) {
    Text("$label  ·  ${String.format(java.util.Locale.getDefault(), "%.2f", value)}", fontSize = 14.sp, color = Color.White)
    Slider(value.coerceIn(range), change, valueRange = range)
}

@Composable
private fun SettingsHub(close: () -> Unit) {
    val ctx = LocalContext.current
    val store = remember(ctx) { Appearance.of(ctx) }
    val v = LocalLook.current
    val sample = remember(ctx) {
        val image = Bitmap.createBitmap(144, 144, Bitmap.Config.ARGB_8888)
        ctx.getDrawable(R.drawable.ic_hub)?.mutate()?.let {
            it.setBounds(0, 0, 144, 144)
            it.draw(Canvas(image))
        }
        image
    }
    Column(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .18f)).systemBarsPadding()
        .verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Kommunalka", Modifier.weight(1f), fontFamily = Barlow, fontSize = 32.sp,
                color = Color.White, style = MaterialTheme.typography.headlineLarge.copy(shadow = labelShadow))
            FilledTonalButton(onClick = close) { Text("Готово") }
        }
        Glass(Modifier.fillMaxWidth().height(146.dp), 34.dp) {
            Row(Modifier.fillMaxSize().padding(horizontal = 22.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                FaceClock(size = 46.sp)
                IconArt(sample, "Настройки лаунчера", Modifier.size(66.dp))
            }
        }
        val engine = rememberCometSwitch()
        Tile("Суперобои CometOS") {
            Toggle("Встроенная сцена", engine.value) { setCometMode(ctx, it) }
            Text(if (engine.value) "Орбита · Наклон, перелистывание и зум. Цвета зависят от Material You."
                else "Прозрачный рабочий стол. Видны системные или живые обои телефона.", fontSize = 14.sp)
            Text("Переключение не заменяет обои Android. Выбранный режим виден на рабочем столе.", fontSize = 13.sp)
        }
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Tile("Обои", Modifier.weight(1f).fillMaxHeight()) {
                Text("Системные и живые", fontSize = 13.sp)
                TextButton({ ctx.openSafely(Intent(Intent.ACTION_SET_WALLPAPER)) }) { Text("Выбрать обои") }
            }
            Tile("Домой", Modifier.weight(1f).fillMaxHeight()) {
                Text("Приложение по умолчанию", fontSize = 13.sp)
                TextButton({ ctx.openSafely(Intent(Settings.ACTION_HOME_SETTINGS)) }) { Text("Выбрать") }
            }
        }
        Tile("Liquid Glass") {
            Toggle("Стекло", v.glass) { store.save(v.copy(glass = it)) }
            Toggle("Material You", v.you) { store.save(v.copy(you = it)) }
            Adjust("Зеркальный блик", v.gleam, 0f..1f) { store.save(v.copy(gleam = it)) }
            Adjust("Размытие, dp", v.blur, 0f..45f) { store.save(v.copy(blur = it)) }
            Text(if (engine.value) "В сцене размывается увеличенная копия фона под стеклом. При нуле остаётся увеличение." else if (LocalBlurAvailable.current) "Размытие применяется ко всему фону окна."
                else "Система отключила размытие окон. Используется тонировка.", fontSize = 13.sp)
        }
        Tile("Иконки · Dark Liquid Glass") {
            Text("Прозрачность меняет только стекло. Глиф сохраняет яркость.", fontSize = 13.sp)
            Adjust("Прозрачность · ${(v.iconTransparency * 100).toInt()} %", v.iconTransparency, 0f..1f) {
                store.save(v.copy(iconTransparency = it.coerceIn(0f, 1f)))
            }
            Adjust("Блик кромки · ${(v.iconRim * 100).toInt()} %", v.iconRim, 0f..1f) {
                store.save(v.copy(iconRim = it.coerceIn(0f, 1f)))
            }
            Adjust("Размытие под иконкой, dp", v.iconBlur, 0f..22f) {
                store.save(v.copy(iconBlur = it.coerceIn(0f, 22f)))
            }
            Text(if (engine.value) "Размывается только сцена под плиткой. При 0 dp размытие выключено."
                 else "Для внешних обоев доступна тонировка. Локальное размытие работает со встроенной сценой.",
                 fontSize = 13.sp)
            TextButton({ store.save(v.copy(iconTransparency = .40f, iconRim = .84f, iconBlur = 12f)) }) {
                Text("Сбросить стиль иконок")
            }
        }
        Tile("Часы") {
            Adjust("Высота цифр", v.stretch, .85f..1.55f) { store.save(v.copy(stretch = it)) }
        }
        Tile("Папки и жесты") {
            Toggle("Миниатюры стопкой в папке 1×1", v.stack) { store.save(v.copy(stack = it)) }
            Toggle("Стеклянная шторка по свайпу вниз", v.shade) { store.save(v.copy(shade = it)) }
            Text("Перетащите значок на другой в сетке. Удерживайте папку и отпустите, чтобы выбрать размер. В доке четыре места без подписей. Свайп вверх открывает поиск.", fontSize = 14.sp)
        }
        Tile("Плавность · Orbit") {
            var fast by remember(ctx) { mutableStateOf(ctx.fastMode()) }
            Toggle("Запрашивать до 120 Гц", fast) { value ->
                fast = value
                ctx.getSharedPreferences("orbit-rate", android.content.Context.MODE_PRIVATE).edit().putBoolean("fast",value).apply()
                (ctx as? android.app.Activity)?.applyOrbitRate()
            }
            Text("Частоту выбирает Android с учётом экрана, температуры и энергосбережения.")
        }
        Tile("Движение") {
            Toggle("Пружинные переходы", v.spring) { store.save(v.copy(spring = it)) }
            Adjust("Упругость", v.bounce, 0f..0.5f) { store.save(v.copy(bounce = it)) }
        }
        OutlinedButton({ store.save(Look()); setCometMode(ctx, true) }, Modifier.fillMaxWidth()) { Text("Сбросить оформление") }
    }
}
