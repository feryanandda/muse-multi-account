package com.fery.musemulti

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.InputFilter
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Menu utama. Berjalan di proses utama dan tidak pernah membuat WebView
 * (WebView hanya hidup di proses akun).
 */
class MainActivity : ComponentActivity() {

    private lateinit var content: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        Notifier.ensureChannels(this)

        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(32))
        }
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Palette.BG)
            isFillViewport = true
            addView(content, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { v, insets ->
            val i = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(i.left, i.top, i.right, i.bottom)
            WindowInsetsCompat.CONSUMED
        }
        setContentView(scroll)

        askNotificationPermission()
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    // ---------------------------------------------------------------- tampilan

    private fun label(s: CharSequence, sp: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = s
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun rowParams(bottom: Int = 0) =
        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            .apply { bottomMargin = bottom }

    private fun render() {
        content.removeAllViews()

        content.addView(label("Muse Multi-Account", 24f, Palette.TEXT, true))
        content.addView(
            label("Satu aplikasi, banyak akun. Login tiap akun terpisah dan tidak saling menimpa.", 14f, Palette.MUTED)
                .apply { setPadding(0, dp(6), 0, dp(20)) }
        )

        val accounts = AccountStore.list(this)
        if (accounts.isEmpty()) {
            content.addView(
                label("Belum ada akun. Tambahkan akun Muse pertamamu di bawah.", 14f, Palette.MUTED)
                    .apply { setPadding(dp(4), dp(8), dp(4), dp(20)) }
            )
        } else {
            accounts.forEach { content.addView(accountCard(it), rowParams(dp(10))) }
        }

        val full = accounts.size >= AccountRegistry.MAX
        val add = label(
            if (full) "Batas ${AccountRegistry.MAX} akun tercapai" else "+ Tambah akun Muse",
            16f, Palette.TEXT, true
        ).apply {
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = roundRect(if (full) Palette.CARD else Palette.ACCENT, dp(16).toFloat())
            if (!full) setOnClickListener { showAdd() }
        }
        content.addView(add, rowParams(dp(28)).apply { topMargin = dp(10) })

        content.addView(label("Pengaturan", 13f, Palette.MUTED, true).apply { setPadding(dp(4), 0, 0, dp(8)) })
        val settings = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundRect(Palette.CARD, dp(16).toFloat())
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }
        settings.addView(
            switchRow(
                "Enter = baris baru",
                "Enter di keyboard pindah baris. Kirim pesan lewat tombol kirim di layar.",
                Settings.enterNewline(this)
            ) { Settings.set(this, Settings.K_ENTER, it) }
        )
        settings.addView(
            switchRow(
                "Notifikasi saat Muse selesai menjawab",
                "Muncul kalau sesi akun itu sedang tidak dibuka. Berhenti kalau akun ditutup dengan tombol Back.",
                Settings.notifyOnReply(this)
            ) { Settings.set(this, Settings.K_NOTIFY, it) }
        )
        content.addView(settings, rowParams(dp(24)))

        content.addView(
            label(
                "Pembungkus web muse.ai, bukan aplikasi resmi Muse. Tiap akun yang terbuka memakai sekitar 80–150 MB RAM.",
                12f, Palette.MUTED
            ).apply { setPadding(dp(4), 0, dp(4), 0) }
        )
        content.addView(label("v${BuildVersion.name(this)}", 12f, Palette.MUTED).apply { setPadding(dp(4), dp(8), 0, 0) })
    }

    private fun accountCard(a: AccountStore.Account): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundRect(Palette.CARD, dp(16).toFloat())
            setPadding(dp(14), dp(12), dp(8), dp(12))
            isClickable = true
            isFocusable = true
            setOnClickListener { open(a.slot) }
            setOnLongClickListener { showRename(a); true }
        }

        val avatar = TextView(this).apply {
            text = a.name.trim().take(1).uppercase().ifEmpty { "?" }
            gravity = Gravity.CENTER
            setTextColor(Palette.TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setTypeface(typeface, Typeface.BOLD)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Palette.forSlot(a.slot))
            }
        }
        row.addView(avatar, LinearLayout.LayoutParams(dp(44), dp(44)))

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, dp(8), 0)
        }
        col.addView(label(a.name, 16f, Palette.TEXT, true))
        col.addView(label("Ketuk untuk membuka · tahan untuk ganti nama", 12f, Palette.MUTED))
        row.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val del = label("×", 26f, Palette.MUTED).apply {
            gravity = Gravity.CENTER
            setOnClickListener { confirmDelete(a) }
        }
        row.addView(del, LinearLayout.LayoutParams(dp(44), dp(44)))
        return row
    }

    private fun switchRow(title: String, desc: String, checked: Boolean, onChange: (Boolean) -> Unit): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(10))
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(label(title, 15f, Palette.TEXT, true))
        col.addView(label(desc, 12f, Palette.MUTED).apply { setPadding(0, dp(2), dp(12), 0) })
        row.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(Switch(this).apply {
            isChecked = checked
            setOnCheckedChangeListener { _, value -> onChange(value) }
        })
        return row
    }

    // ---------------------------------------------------------------- aksi

    private fun open(slot: Int) {
        startActivity(
            Intent(this, AccountRegistry.activityClass(slot)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    private fun nameInput(initial: String): Pair<EditText, FrameLayout> {
        val input = EditText(this).apply {
            hint = "Nama akun (bebas)"
            setText(initial)
            setSelection(text.length)
            setSingleLine()
            filters = arrayOf(InputFilter.LengthFilter(24))
            setTextColor(Palette.TEXT)
            setHintTextColor(Palette.MUTED)
        }
        val box = FrameLayout(this).apply {
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(input)
        }
        return input to box
    }

    private fun showAdd() {
        if (AccountStore.list(this).size >= AccountRegistry.MAX) {
            Toast.makeText(this, "Batas ${AccountRegistry.MAX} akun tercapai", Toast.LENGTH_SHORT).show()
            return
        }
        val (input, box) = nameInput("")
        val dialog = AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Tambah akun Muse")
            .setView(box)
            .setPositiveButton("Tambah & buka") { _, _ ->
                val acc = AccountStore.add(this, input.text.toString())
                if (acc != null) {
                    render()
                    open(acc.slot)
                }
            }
            .setNegativeButton("Batal", null)
            .create()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
    }

    private fun showRename(a: AccountStore.Account) {
        val (input, box) = nameInput(a.name)
        val dialog = AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Ganti nama akun")
            .setView(box)
            .setPositiveButton("Simpan") { _, _ ->
                val n = input.text.toString().trim()
                if (n.isNotEmpty()) {
                    AccountStore.rename(this, a.slot, n)
                    render()
                }
            }
            .setNegativeButton("Batal", null)
            .create()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
    }

    private fun confirmDelete(a: AccountStore.Account) {
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Hapus akun \"${a.name}\"?")
            .setMessage("Sesi login akun ini ikut terhapus. Tindakan ini tidak bisa dibatalkan.")
            .setPositiveButton("Hapus") { _, _ -> delete(a) }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun delete(a: AccountStore.Account) {
        AccountStore.remove(this, a.slot)
        Wipe.request(this, a.slot)
        sendBroadcast(
            Intent(AccountRegistry.ACTION_WIPE)
                .setPackage(packageName)
                .putExtra(AccountRegistry.EXTRA_SLOT, a.slot)
        )
        Notifier.cancelReply(this, a.slot)
        render()
    }
}

private object BuildVersion {
    fun name(ctx: android.content.Context): String = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: ""
    } catch (_: Exception) {
        ""
    }
}
