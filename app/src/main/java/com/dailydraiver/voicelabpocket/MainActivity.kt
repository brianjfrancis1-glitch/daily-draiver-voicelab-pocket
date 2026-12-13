package com.dailydraiver.voicelabpocket

import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import com.k2fsa.sherpa.onnx.GeneratedAudio
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Daily DrAiver Voice Lab - Pocket Edition V1.
 * Offline text-to-speech with the free Kokoro voices (Apache 2.0), run by sherpa-onnx.
 * Other apps (for example Glacier) can ask it to speak with the intent action
 * com.dailydraiver.voicelab.SPEAK, extra "text" (and optional extra "voice", e.g. "Lewis").
 */
class MainActivity : Activity() {

    private data class Voice(val name: String, val note: String, val sid: Int, val speed: Float)

    // Speaker numbers checked against the model's own list (kokoro-int8-multi-lang-v1_0).
    private val voices = listOf(
        Voice("George", "UK male · Brian", 26, 1.00f),
        Voice("Daniel", "UK male · ME", 24, 1.05f),
        Voice("Fable", "UK male · Office U", 25, 1.08f),
        Voice("Lewis", "UK male · Clawd", 27, 0.95f),
        Voice("Emma", "UK female · Gem Gem", 21, 1.05f),
        Voice("Isabella", "UK female", 22, 1.00f),
        Voice("Alice", "UK female", 20, 1.00f),
        Voice("Lily", "UK female", 23, 1.00f),
    )

    private val cyan = Color.parseColor("#3FD4FF")
    private val ink = Color.parseColor("#EAF6FF")
    private val dim = Color.parseColor("#93B6CC")
    private val bg = Color.parseColor("#050A14")

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var tts: OfflineTts? = null
    private var track: AudioTrack? = null
    private var last: GeneratedAudio? = null
    private var lastKey = ""
    private var pendingSpeak = false
    @Volatile private var stopBatch = false
    private var batchRunning = false

    private lateinit var input: EditText
    private lateinit var status: TextView
    private lateinit var voicePicker: Spinner
    private lateinit var speedLabel: TextView
    private lateinit var speedBar: SeekBar
    private lateinit var speakBtn: Button
    private lateinit var stopBtn: Button
    private lateinit var saveBtn: Button
    private lateinit var openBtn: Button
    private lateinit var batchBtn: Button

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        buildUi()
        handleIntent(intent)
        startEngine()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onDestroy() {
        stopAudio()
        worker.execute { tts?.release(); tts = null }
        worker.shutdown()
        super.onDestroy()
    }

    // ---------- interface ----------
    private fun buildUi() {
        val prefs = getSharedPreferences("voicelab", MODE_PRIVATE)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(28), dp(20), dp(28))
            setBackgroundColor(bg)
        }
        val title = SpannableString("Daily DrAiver Voice Lab").apply {
            setSpan(ForegroundColorSpan(cyan), 8, 10, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        root.addView(TextView(this).apply {
            text = title; setTextColor(ink); textSize = 26f
            setTypeface(typeface, Typeface.BOLD_ITALIC)
        })
        root.addView(label("Pocket Edition · works offline", dim, 15f))

        status = label("Starting…", cyan, 15f).apply { setPadding(0, dp(14), 0, dp(6)) }
        root.addView(status)

        input = EditText(this).apply {
            hint = "Type what you want said… For a batch, put one line per recording."
            setText(prefs.getString("text", "Good afternoon. Welcome to Daily DrAiver Studios."))
            setTextColor(ink); setHintTextColor(dim); textSize = 17f
            minLines = 5; gravity = Gravity.TOP or Gravity.START
            background = box(Color.parseColor("#0B1626"), Color.parseColor("#3340D2FF"))
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        root.addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        root.addView(label("Voice", dim, 14f).apply { setPadding(0, dp(18), 0, dp(4)) })
        voicePicker = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item,
                voices.map { "${it.name}  ·  ${it.note}" })
            setSelection(prefs.getInt("voice", 0).coerceIn(0, voices.size - 1))
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(p: AdapterView<*>?, v: android.view.View?, pos: Int, id: Long) {
                    speedBar.progress = ((voices[pos].speed - 0.7f) * 100).toInt()
                }
                override fun onNothingSelected(p: AdapterView<*>?) {}
            }
        }
        root.addView(voicePicker)

        speedLabel = label("Speed 100%", dim, 14f).apply { setPadding(0, dp(16), 0, dp(4)) }
        root.addView(speedLabel)
        speedBar = SeekBar(this).apply {
            max = 60 // 0.70x .. 1.30x
            progress = prefs.getInt("speed", 30)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) { speedLabel.text = "Speed ${70 + p}%" }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        speedLabel.text = "Speed ${70 + speedBar.progress}%"
        root.addView(speedBar)

        // Three buttons of equal size and weight.
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(20), 0, 0) }
        speakBtn = button("Speak") { speak() }
        stopBtn = button("Stop") { stopAudio(); if (batchRunning) { stopBatch = true; setStatus("Stopping after the current line…") } else setStatus("Stopped.") }
        saveBtn = button("Save") { save() }
        listOf(speakBtn, stopBtn, saveBtn).forEachIndexed { i, b ->
            row.addView(b, LinearLayout.LayoutParams(0, dp(54), 1f).apply { if (i > 0) marginStart = dp(10) })
        }
        root.addView(row)
        // Batch row: two buttons of equal size and weight.
        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(10), 0, 0) }
        openBtn = button("Open text file") { openTextFile() }
        batchBtn = button("Record each line") { batch() }
        listOf(openBtn, batchBtn).forEachIndexed { i, b ->
            row2.addView(b, LinearLayout.LayoutParams(0, dp(54), 1f).apply { if (i > 0) marginStart = dp(10) })
        }
        root.addView(row2)
        speakBtn.isEnabled = false
        batchBtn.isEnabled = false

        root.addView(label("Free Kokoro voices (Apache 2.0 licence), running on this phone. Saved files go to Downloads › Voice Lab. Batches go in their own numbered folder with an index list.", dim, 13f)
            .apply { setPadding(0, dp(22), 0, 0) })

        setContentView(ScrollView(this).apply { setBackgroundColor(bg); addView(root) })
    }

    private fun label(t: String, c: Int, size: Float) = TextView(this).apply { text = t; setTextColor(c); textSize = size }

    private fun box(fill: Int, stroke: Int) = GradientDrawable().apply {
        setColor(fill); cornerRadius = dp(12).toFloat(); setStroke(dp(1), stroke)
    }

    private fun button(t: String, onTap: () -> Unit) = Button(this).apply {
        text = t; isAllCaps = false; textSize = 17f; setTextColor(ink)
        background = box(Color.parseColor("#1A3FD4FF"), cyan)
        setOnClickListener { onTap() }
    }

    private fun setStatus(t: String) { status.text = t }

    // ---------- engine ----------
    private fun startEngine() {
        setStatus("Getting the voices ready…")
        worker.execute {
            try {
                val dir = File(filesDir, "kokoro")
                val ready = File(dir, ".ready_v1")
                if (!ready.exists()) {
                    main.post { setStatus("First-time setup: unpacking the voices. This takes about a minute…") }
                    dir.deleteRecursively()
                    copyAssets("kokoro", dir)
                    ready.writeText("ok")
                }
                val config = OfflineTtsConfig(
                    model = OfflineTtsModelConfig(
                        kokoro = OfflineTtsKokoroModelConfig(
                            model = "$dir/model.int8.onnx",
                            voices = "$dir/voices.bin",
                            tokens = "$dir/tokens.txt",
                            dataDir = "$dir/espeak-ng-data",
                            lexicon = "$dir/lexicon-gb-en.txt",
                            lang = "en",
                        ),
                        numThreads = 4,
                        debug = false,
                        provider = "cpu",
                    ),
                    maxNumSentences = 1,
                )
                tts = OfflineTts(config = config)
                main.post {
                    setStatus("Ready. Type something and press Speak.")
                    speakBtn.isEnabled = true
                    batchBtn.isEnabled = true
                    if (pendingSpeak) { pendingSpeak = false; speak() }
                }
            } catch (t: Throwable) {
                main.post { setStatus("Couldn't start the voices: ${t.message}") }
            }
        }
    }

    private fun copyAssets(path: String, dest: File) {
        val children = assets.list(path) ?: emptyArray()
        if (children.isEmpty()) {
            dest.parentFile?.mkdirs()
            assets.open(path).use { i -> FileOutputStream(dest).use { o -> i.copyTo(o, 1 shl 16) } }
        } else {
            dest.mkdirs()
            for (c in children) copyAssets("$path/$c", File(dest, c))
        }
    }

    // The screen keeps the real spelling; the voice gets the spoken one.
    private fun spoken(t: String): String = t
        .replace('’', '\'').replace('‘', '\'')
        .replace("Daily DrAiver", "Daily Driver").replace("DrAiver", "Driver")
        .replace("Office U", "Office You").replace("Clawd", "Clawed")

    private fun speak() {
        val engine = tts ?: run { pendingSpeak = true; return }
        val text = input.text.toString().trim()
        if (text.isEmpty()) { setStatus("Type something first."); return }
        val pos = voicePicker.selectedItemPosition.coerceIn(0, voices.size - 1)
        val v = voices[pos]
        val speed = (70 + speedBar.progress) / 100f
        getSharedPreferences("voicelab", MODE_PRIVATE).edit()
            .putString("text", text).putInt("voice", pos).putInt("speed", speedBar.progress).apply()
        val key = "$text|${v.sid}|$speed"
        val cached = last
        if (cached != null && key == lastKey) { play(cached); setStatus("Playing again."); return }
        speakBtn.isEnabled = false
        setStatus("${v.name} is getting ready to speak…")
        worker.execute {
            try {
                val t0 = System.currentTimeMillis()
                val audio = engine.generate(spoken(text), v.sid, speed)
                val secs = (System.currentTimeMillis() - t0) / 1000.0
                val len = audio.samples.size.toDouble() / audio.sampleRate
                main.post {
                    last = audio; lastKey = key
                    speakBtn.isEnabled = true
                    setStatus(String.format(Locale.UK, "%s · made in %.1fs · %.1fs of speech", v.name, secs, len))
                    play(audio)
                }
            } catch (t: Throwable) {
                main.post { speakBtn.isEnabled = true; setStatus("Something went wrong: ${t.message}") }
            }
        }
    }

    private fun play(a: GeneratedAudio) {
        stopAudio()
        if (a.samples.isEmpty()) return
        val t = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                .setSampleRate(a.sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(a.samples.size * 4)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        t.write(a.samples, 0, a.samples.size, AudioTrack.WRITE_BLOCKING)
        t.play()
        track = t
    }

    private fun stopAudio() {
        track?.let { try { it.stop() } catch (_: Throwable) {}; it.release() }
        track = null
    }

    // Writes a recording into Downloads/<folder>/<name> (no storage permission needed on Android 10+).
    private fun saveWav(a: GeneratedAudio, folder: String, name: String) {
        val tmp = File(cacheDir, "voicelab_tmp.wav")
        if (!a.save(tmp.absolutePath)) error("could not write the recording")
        saveFile(folder, name, "audio/wav") { o -> tmp.inputStream().use { it.copyTo(o) } }
        tmp.delete()
    }

    private fun saveFile(folder: String, name: String, mime: String, write: (java.io.OutputStream) -> Unit) {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
        }
        val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("could not create $name")
        contentResolver.openOutputStream(uri)!!.use(write)
    }

    private fun stamp() = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.UK).format(Date())

    private fun save() {
        val a = last ?: run { setStatus("Press Speak first, then Save."); return }
        saveBtn.isEnabled = false
        worker.execute {
            try {
                val name = "VoiceLab_${stamp()}.wav"
                saveWav(a, "Download/Voice Lab", name)
                main.post { saveBtn.isEnabled = true; setStatus("Saved: Downloads › Voice Lab › $name") }
            } catch (t: Throwable) {
                main.post { saveBtn.isEnabled = true; setStatus("Couldn't save: ${t.message}") }
            }
        }
    }

    // ---------- batch: one recording per line ----------
    private fun openTextFile() {
        val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("text/*")
        try { startActivityForResult(pick, PICK_TEXT) } catch (t: Throwable) { setStatus("No file picker available.") }
    }

    @Deprecated("Simple single-activity app")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != PICK_TEXT || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            val text = contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }.take(200_000)
            input.setText(text)
            val n = text.lines().count { it.isNotBlank() }
            setStatus("Loaded $n lines. Choose a voice, then tap Record each line.")
        } catch (t: Throwable) { setStatus("Couldn't open that file: ${t.message}") }
    }

    private fun batch() {
        val engine = tts ?: return
        val lines = input.text.toString().lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) { setStatus("Put one line per recording in the box first."); return }
        val v = voices[voicePicker.selectedItemPosition.coerceIn(0, voices.size - 1)]
        val speed = (70 + speedBar.progress) / 100f
        val folderName = "Batch_${stamp()}_${v.name}"
        val folder = "Download/Voice Lab/$folderName"
        stopAudio(); stopBatch = false; batchRunning = true
        listOf(speakBtn, saveBtn, openBtn, batchBtn).forEach { it.isEnabled = false }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        worker.execute {
            val index = StringBuilder("number,voice,speed,text\n")
            var done = 0
            var problem: String? = null
            for ((n, line) in lines.withIndex()) {
                if (stopBatch) break
                main.post { setStatus("Recording ${n + 1} of ${lines.size} with ${v.name}…") }
                try {
                    val audio = engine.generate(spoken(line), v.sid, speed)
                    val name = String.format(Locale.UK, "%03d.wav", n + 1)
                    saveWav(audio, folder, name)
                    index.append(String.format(Locale.UK, "%03d", n + 1)).append(',').append(v.name).append(',')
                        .append(speed).append(",\"").append(line.replace("\"", "\"\"")).append("\"\n")
                    done++
                } catch (t: Throwable) { problem = "line ${n + 1}: ${t.message}"; break }
            }
            try { saveFile(folder, "index.csv", "text/csv") { it.write(index.toString().toByteArray()) } } catch (_: Throwable) {}
            val msg = when {
                problem != null -> "Stopped at $problem. $done recorded and kept in Downloads › Voice Lab › $folderName."
                done < lines.size -> "Stopped after $done of ${lines.size}. Kept in Downloads › Voice Lab › $folderName."
                else -> "All ${lines.size} recorded. Downloads › Voice Lab › $folderName (with index.csv)."
            }
            main.post {
                batchRunning = false
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                listOf(speakBtn, saveBtn, openBtn, batchBtn).forEach { it.isEnabled = true }
                setStatus(msg)
            }
        }
    }

    // ---------- requests from other apps (e.g. Glacier) ----------
    private fun handleIntent(i: Intent?) {
        if (i?.action != ACTION_SPEAK) return
        val text = i.getStringExtra("text") ?: return
        input.setText(text)
        i.getStringExtra("voice")?.let { want ->
            val idx = voices.indexOfFirst { it.name.equals(want, ignoreCase = true) }
            if (idx >= 0) voicePicker.setSelection(idx)
        }
        if (tts != null) speak() else pendingSpeak = true
    }

    companion object {
        const val ACTION_SPEAK = "com.dailydraiver.voicelab.SPEAK"
        private const val PICK_TEXT = 7
    }
}
