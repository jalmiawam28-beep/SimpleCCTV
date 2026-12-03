package com.cctv.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.text.InputType
import android.view.WindowManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.io.DataInputStream
import java.net.InetSocketAddress
import java.net.Socket

class MonitorActivity : AppCompatActivity() {

    private lateinit var ipInput: EditText
    private lateinit var status: TextView
    private lateinit var image: ImageView

    @Volatile private var socket: Socket? = null
    @Volatile private var running = false
    private var track: AudioTrack? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val pad = Ui.dp(this, 12)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        ipInput = EditText(this).apply {
            hint = "IP kamera, mis. 192.168.1.10"
            setHintTextColor(0xFF888888.toInt())
            setTextColor(0xFFFFFFFF.toInt())
            inputType = InputType.TYPE_CLASS_PHONE
            setSingleLine()
            setText(getSharedPreferences("cctv", MODE_PRIVATE).getString("ip", ""))
        }
        row.addView(ipInput, LinearLayout.LayoutParams(0, -2, 1f))
        val btn = Ui.button(this, "Hubungkan")
        btn.setOnClickListener { connect() }
        row.addView(btn, LinearLayout.LayoutParams(-2, -2))
        root.addView(row, LinearLayout.LayoutParams(-1, -2))

        status = Ui.text(this, "Belum terhubung", 14f)
        root.addView(status, LinearLayout.LayoutParams(-1, -2))

        image = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        root.addView(image, LinearLayout.LayoutParams(-1, 0, 1f))

        setContentView(root)
    }

    private fun setStatus(s: String) = runOnUiThread { status.text = s }

    private fun connect() {
        val ip = ipInput.text.toString().trim()
        if (ip.isEmpty()) {
            status.text = "Isi IP kamera dulu."
            return
        }
        getSharedPreferences("cctv", MODE_PRIVATE).edit().putString("ip", ip).apply()
        disconnect()
        running = true
        status.text = "Menghubungkan ke $ip ..."

        Thread {
            try {
                val s = Socket()
                s.connect(InetSocketAddress(ip, CameraActivity.PORT), 5000)
                s.tcpNoDelay = true
                socket = s
                setStatus("Terhubung ke $ip")

                val minBuf = AudioTrack.getMinBufferSize(
                    CameraActivity.SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
                )
                val at = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(CameraActivity.SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(maxOf(minBuf, 8192))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
                track = at
                at.play()

                val input = DataInputStream(s.getInputStream().buffered(64 * 1024))
                while (running) {
                    val type = input.readUnsignedByte()
                    val len = input.readInt()
                    if (len < 0 || len > 5_000_000) throw java.io.IOException("Data tidak valid")
                    val data = ByteArray(len)
                    input.readFully(data)
                    when (type) {
                        CameraActivity.TYPE_VIDEO -> showFrame(data)
                        CameraActivity.TYPE_AUDIO -> at.write(data, 0, data.size)
                    }
                }
            } catch (e: Exception) {
                if (running) setStatus("Terputus: ${e.message}")
            } finally {
                releaseAudio()
            }
        }.start()
    }

    private fun showFrame(data: ByteArray) {
        if (data.size <= 2) return
        val rot = ((data[0].toInt() and 0xFF) shl 8) or (data[1].toInt() and 0xFF)
        var bmp = BitmapFactory.decodeByteArray(data, 2, data.size - 2) ?: return
        if (rot != 0) {
            val m = Matrix().apply { postRotate(rot.toFloat()) }
            bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        }
        val final = bmp
        runOnUiThread { image.setImageBitmap(final) }
    }

    private fun releaseAudio() {
        try { track?.stop() } catch (_: Exception) {}
        try { track?.release() } catch (_: Exception) {}
        track = null
    }

    private fun disconnect() {
        running = false
        try { socket?.close() } catch (_: Exception) {}
        socket = null
    }

    override fun onDestroy() {
        disconnect()
        super.onDestroy()
    }
}
