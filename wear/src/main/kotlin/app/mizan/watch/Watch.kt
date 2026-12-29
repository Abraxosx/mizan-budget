package app.mizan.watch

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.concurrent.futures.CallbackToFutureAdapter
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.DimensionBuilders.sp
import androidx.wear.protolayout.DimensionBuilders.wrap
import androidx.wear.protolayout.LayoutElementBuilders as L
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import com.google.common.util.concurrent.ListenableFuture

/** What the phone sent last. Only words that are ready to be shown: the watch knows no ledger and no accounts. */
internal class Shown(val title: String, val amount: String, val hint: String, val shortcuts: List<Pair<String, String>>) {
    companion object {
        private fun store(c: Context) = c.getSharedPreferences("shown", Context.MODE_PRIVATE)
        fun read(c: Context): Shown? = store(c).run {
            val amount = getString("amount", null) ?: return null
            Shown(getString("title", "").orEmpty(), amount, getString("hint", "").orEmpty(), (0..2).mapNotNull { i -> getString("key$i", null)?.let { it to getString("name$i", "").orEmpty() } })
        }
        fun write(c: Context, title: String, amount: String?, hint: String, keys: List<String>, names: List<String>) = store(c).edit().clear().apply {
            if (amount != null) { putString("title", title); putString("amount", amount); putString("hint", hint); keys.zip(names).take(3).forEachIndexed { i, (k, n) -> putString("key$i", k); putString("name$i", n) } }
        }.apply()
    }
}

/** The phone writes, the watch redraws. */
class FromPhone : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        for (e in events) if (e.dataItem.uri.path == "/mizan/safe") {
            val m = DataMapItem.fromDataItem(e.dataItem).dataMap
            Shown.write(this, m.getString("title", ""), m.getString("amount"), m.getString("hint", ""), m.getStringArrayList("keys").orEmpty(), m.getStringArrayList("names").orEmpty())
        }
        TileService.getUpdater(this).requestUpdate(SafeTile::class.java)
    }
}

/** What is left, up to three shortcuts, and a microphone. */
class SafeTile : TileService() {
    override fun onTileRequest(request: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> = now(
        TileBuilders.Tile.Builder().setResourcesVersion("1").setFreshnessIntervalMillis(30 * 60_000L)
            .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(layout())).build(),
    )

    override fun onTileResourcesRequest(request: RequestBuilders.ResourcesRequest): ListenableFuture<ResourceBuilders.Resources> = now(
        ResourceBuilders.Resources.Builder().setVersion("1").addIdToImageMapping("mic", ResourceBuilders.ImageResource.Builder().setAndroidResourceByResId(ResourceBuilders.AndroidImageResourceByResId.Builder().setResourceId(R.drawable.ic_mic).build()).build()).build(),
    )

    private fun <T : Any> now(x: T): ListenableFuture<T> = CallbackToFutureAdapter.getFuture { it.set(x); "tile" }

    private fun text(s: String, size: Float, color: Int, bold: Boolean = false, lines: Int = 1) = L.Text.Builder().setText(s).setMaxLines(lines).setOverflow(L.TEXT_OVERFLOW_ELLIPSIZE)
        .setFontStyle(L.FontStyle.Builder().setSize(sp(size)).setColor(argb(color)).setWeight(if (bold) L.FONT_WEIGHT_BOLD else L.FONT_WEIGHT_NORMAL).build()).build()
    private fun gap(h: Float) = L.Spacer.Builder().setHeight(dp(h)).setWidth(dp(6f)).build()
    private fun tap(key: String?): ModifiersBuilders.Clickable = ModifiersBuilders.Clickable.Builder().setId(key ?: "say").setOnClick(
        ActionBuilders.LaunchAction.Builder().setAndroidActivity(ActionBuilders.AndroidActivity.Builder().setPackageName(packageName).setClassName(SayActivity::class.java.name).apply { if (key != null) addKeyToExtraMapping("key", ActionBuilders.stringExtra(key)) }.build()).build(),
    ).build()
    private fun button(inside: L.LayoutElement, key: String?, round: Boolean, spoken: String) = L.Box.Builder().setWidth(if (round) dp(48f) else dp(56f)).setHeight(dp(48f)).addContent(inside).setModifiers(
        ModifiersBuilders.Modifiers.Builder().setClickable(tap(key)).setSemantics(ModifiersBuilders.Semantics.Builder().setContentDescription(spoken).build())
            .setBackground(ModifiersBuilders.Background.Builder().setColor(argb(if (round) 0xFF0F766E.toInt() else 0xFF26322F.toInt())).setCorner(ModifiersBuilders.Corner.Builder().setRadius(dp(24f)).build()).build())
            .setPadding(ModifiersBuilders.Padding.Builder().setAll(dp(4f)).build()).build(),
    ).build()

    private fun layout(): L.LayoutElement {
        val x = Shown.read(this)
        val c = L.Column.Builder().setWidth(expand()).setHeight(wrap()).setHorizontalAlignment(L.HORIZONTAL_ALIGN_CENTER)
        if (x == null) c.addContent(text(getString(R.string.open_phone), 14f, 0xFFE8EFEC.toInt(), lines = 4)) else {
            c.addContent(text(x.title, 13f, 0xFF9DB0AA.toInt())).addContent(text(x.amount, 25f, 0xFFFFFFFF.toInt(), bold = true))
            if (x.hint.isNotEmpty()) c.addContent(text(x.hint, 12f, 0xFF9DB0AA.toInt()))
            if (x.shortcuts.isNotEmpty()) c.addContent(gap(6f)).addContent(L.Row.Builder().apply { x.shortcuts.forEachIndexed { i, (k, n) -> if (i > 0) addContent(gap(1f)); addContent(button(text(n, 11f, 0xFFE8EFEC.toInt(), lines = 2), k, false, n)) } }.build())
        }
        c.addContent(gap(6f)).addContent(button(L.Image.Builder().setResourceId("mic").setWidth(dp(24f)).setHeight(dp(24f)).build(), null, true, getString(R.string.say)))
        return L.Box.Builder().setWidth(expand()).setHeight(expand()).addContent(c.build()).setModifiers(ModifiersBuilders.Modifiers.Builder().setPadding(ModifiersBuilders.Padding.Builder().setStart(dp(14f)).setEnd(dp(14f)).build()).build()).build()
    }
}

/** Passes on a shortcut at once, or listens to one sentence such as "coffee 3000". The phone writes the entry. */
class SayActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val key = intent.getStringExtra("key")
        if (key != null) send("/mizan/log", key)
        else if (savedInstanceState == null) runCatching {
            @Suppress("DEPRECATION")
            startActivityForResult(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_PROMPT, getString(R.string.say)), 1)
        }.onFailure { finish() }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        val said = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (said.isNullOrBlank()) finish() else send("/mizan/say", said)
    }

    private fun send(path: String, text: String) {
        Wearable.getNodeClient(this).connectedNodes.addOnCompleteListener { t ->
            val nodes = if (t.isSuccessful) t.result.orEmpty() else emptyList()
            for (n in nodes) Wearable.getMessageClient(this).sendMessage(n.id, path, text.toByteArray())
            Toast.makeText(this, if (nodes.isEmpty()) R.string.far else R.string.sent, Toast.LENGTH_SHORT).show()
            finish()
        }
    }
}
