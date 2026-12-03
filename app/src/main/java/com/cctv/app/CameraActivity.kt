package com.cctv.app

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.util.Size
import android.view.Gravity
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors

class CameraActivity : AppCompatActivity() {

    private lateinit var previewView: PreviewView
    private lateinit var status: TextView

    private val lock = Any()
    @Volatile private var out: DataOutputStream? = null
    @Volatile private var client: Socket? = null
    @Volatile private var running = false
    private var server: ServerSocket? = null
    private var audioRecord: AudioRecord? = null
    private val analysisExecutor = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val root = FrameLayout(this)
        previewView = PreviewView(this)
        root.addView(previewView, FrameLayout.LayoutParams(-1, -1))
        status = Ui.text(this, "Menyiapkan...", 14f).apply {
            setBackgroundColor(0xAA000000.toInt())
            val p = Ui.dp(this@CameraActivity, 8)
            setPadding(p, p, p, p)
        }
        root.addView(status, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        setContentView(root)

        val perms = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        if (perms.all { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }) {
            startAll()
        } else {
            ActivityCompat.requestPermissions(this, perms, 1)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
            startAll()
        } else {
            status.text = "Izin kamera dan mikrofon diperlukan."
        }
    }

    private fun startAll() {
        running = true
        startServer()
        startCamera()
        startAudio()
    }

    private fun localIp(): String {
        try {
            for (ni in NetworkInterface.getNetworkInterfaces()) {
                for (addr in ni.inetAddresses) {
                    if (!addr.isLoopbackAddress && addr is Inet4Address && addr.isSiteLocalAddress) {
                        return addr.hostAddress ?: ""
                    }
                }
            }
        } catch (_: Exception) {
        }
        return "(tidak ada Wi-Fi)"
    }

    private fun setStatus(s: String) = runOnUiThread { status.text = s }

    private fun startServer() {
        Thread {
            try {
                val ss = ServerSocket(PORT)
                server = ss
                setStatus("Kamera aktif. IP: ${localIp()}  Port: $PORT\nMenunggu monitor...")
                while (running) {
                    val s = ss.accept()
                    s.tcpNoDelay = true
                    closeClient()
                    synchronized(lock) {
                        client = s
                        out = DataOutputStream(s.getOutputStream().buffered(64 * 1024))
                    }
                    setStatus("Monitor terhubung.\nIP: ${localIp()}  Port: $PORT")
                }
            } catch (e: Exception) {
                if (running) setStatus("Server error: ${e.message}")
            }
        }.start()
    }

    private fun closeClient() {
        synchronized(lock) {
            try { client?.close() } catch (_: Exception) {}
            client = null
            out = null
        }
    }

    private fun send(type: Int, payload: ByteArray, len: Int = payload.size) {
        val o = out ?: return
        try {
            synchronized(lock) {
                o.writeByte(type)
                o.writeInt(len)
                o.write(payload, 0, len)
                o.flush()
            }
        } catch (_: Exception) {
            closeClient()
            setStatus("Monitor terputus. Menunggu monitor...\nIP: ${localIp()}  Port: $PORT")
        }
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val provider = future.get()
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
            val analysis = ImageAnalysis.Builder()
                .setTargetResolution(Size(640, 480))
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            analysis.setAnalyzer(analysisExecutor) { image ->
                try {
                    if (out != null) {
                        val jpeg = image.toJpeg(55)
                        val bos = ByteArrayOutputStream(jpeg.size + 2)
                        val rot = image.imageInfo.rotationDegrees
                        bos.write((rot shr 8) and 0xFF)
                        bos.write(rot and 0xFF)
                        bos.write(jpeg)
                        send(TYPE_VIDEO, bos.toByteArray())
                    }
                } catch (_: Exception) {
                } finally {
                    image.close()
                }
            }
            provider.unbindAll()
            provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
        }, ContextCompat.getMainExecutor(this))
    }

    private fun startAudio() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return
        Thread {
            try {
                val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                val rec = AudioRecord(
                    MediaRecorder.AudioSource.MIC, SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(minBuf, 4096)
                )
                audioRecord = rec
                rec.startRecording()
                val buf = ByteArray(1280)
                while (running) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n > 0 && out != null) send(TYPE_AUDIO, buf, n)
                }
                rec.stop()
                rec.release()
            } catch (e: Exception) {
                setStatus("Audio error: ${e.message}")
            }
        }.start()
    }

    private fun ImageProxy.toJpeg(quality: Int): ByteArray {
        val w = width
        val h = height
        val nv21 = ByteArray(w * h * 3 / 2)
        val yP = planes[0]
        val uP = planes[1]
        val vP = planes[2]
        val yBuf = yP.buffer
        var pos = 0
        for (row in 0 until h) {
            yBuf.position(row * yP.rowStride)
            yBuf.get(nv21, pos, w)
            pos += w
        }
        val uBuf = uP.buffer
        val vBuf = vP.buffer
        for (row in 0 until h / 2) {
            for (col in 0 until w / 2) {
                nv21[pos++] = vBuf.get(row * vP.rowStride + col * vP.pixelStride)
                nv21[pos++] = uBuf.get(row * uP.rowStride + col * uP.pixelStride)
            }
        }
        val yuv = YuvImage(nv21, ImageFormat.NV21, w, h, null)
        val os = ByteArrayOutputStream()
        yuv.compressToJpeg(Rect(0, 0, w, h), quality, os)
        return os.toByteArray()
    }

    override fun onDestroy() {
        running = false
        closeClient()
        try { server?.close() } catch (_: Exception) {}
        analysisExecutor.shutdown()
        super.onDestroy()
    }

    companion object {
        const val PORT = 8888
        const val SAMPLE_RATE = 16000
        const val TYPE_VIDEO = 1
        const val TYPE_AUDIO = 2
    }
}
