package com.fliptabla

import android.app.Activity
import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import java.io.File
import android.graphics.Color
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.sqrt

class MainActivity : Activity(), SensorEventListener {
    private lateinit var sensores: SensorManager
    private val nombres = listOf("Kickflip", "Heelflip", "360 Shove-it", "Impossible")
    private val botones = mutableListOf<Button>()
    private var grabadora: MediaRecorder? = null
    private var grabando = -1
    private var reproductor: MediaPlayer? = null
    private lateinit var texto: TextView
    private lateinit var marcador: TextView

    private var enTruco = false
    private var inicio = 0L
    private var anterior = 0L
    private var quieto = 0f
    private val giro = FloatArray(3)   // grados acumulados en X, Y, Z
    private var puntos = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        sensores = getSystemService(SENSOR_SERVICE) as SensorManager

        texto = etiqueta("¡Haz un flip!", 36f)
        marcador = etiqueta("Puntos: 0", 22f)
        val aviso = etiqueta("Toca un botón para grabar y vuelve a tocarlo para parar. Sujeta bien el móvil.", 14f)
        nombres.indices.forEach { i ->
            botones.add(Button(this).apply {
                text = "Grabar " + nombres[i]
                setOnClickListener { alternarGrabacion(i) }
            })
        }

        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.rgb(24, 24, 28))
            setPadding(48, 48, 48, 48)
            addView(texto)
            addView(marcador)
            botones.forEach { addView(it) }
            addView(aviso)
        })
    }

    private fun archivo(i: Int) = File(filesDir, "giro$i.m4a")

    private fun alternarGrabacion(i: Int) {
        if (grabando >= 0) {
            if (grabando == i) pararGrabacion()
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
            return
        }
        reproductor?.release()
        reproductor = null
        @Suppress("DEPRECATION")
        val nueva = MediaRecorder()
        try {
            nueva.setAudioSource(MediaRecorder.AudioSource.MIC)
            nueva.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            nueva.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            nueva.setAudioSamplingRate(44100)
            nueva.setAudioEncodingBitRate(128000)
            nueva.setOutputFile(File(filesDir, "nuevo.m4a").absolutePath)
            nueva.prepare()
            nueva.start()
        } catch (e: Exception) {
            nueva.release()
            texto.text = "No se pudo grabar"
            return
        }
        grabadora = nueva
        grabando = i
        enTruco = false
        botones[i].text = "Parar grabación"
        texto.text = "Grabando " + nombres[i]
    }

    private fun pararGrabacion() {
        val i = grabando
        if (i < 0) return
        val bien = try {
            grabadora?.stop()
            File(filesDir, "nuevo.m4a").renameTo(archivo(i))
        } catch (e: RuntimeException) {
            false   // grabación demasiado corta
        }
        grabadora?.release()
        grabadora = null
        grabando = -1
        botones[i].text = "Grabar " + nombres[i]
        texto.text = if (bien) "Guardado" else "Muy corto, repite"
    }

    private fun sonar(i: Int) {
        reproductor?.release()
        reproductor = null
        if (archivo(i).exists()) {
            reproductor = MediaPlayer().apply {
                setDataSource(archivo(i).absolutePath)
                prepare()
                start()
            }
        }
    }

    private fun etiqueta(t: String, tam: Float) = TextView(this).apply {
        text = t
        textSize = tam
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        setPadding(0, 24, 0, 24)
    }

    override fun onResume() {
        super.onResume()
        val giroscopio = sensores.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        if (giroscopio == null) texto.text = "Este móvil no tiene giroscopio"
        else sensores.registerListener(this, giroscopio, SensorManager.SENSOR_DELAY_GAME)
    }

    override fun onPause() {
        super.onPause()
        sensores.unregisterListener(this)
        pararGrabacion()
        reproductor?.release()
        reproductor = null
        enTruco = false
    }

    override fun onSensorChanged(e: SensorEvent) {
        val dt = if (anterior == 0L) 0f else (e.timestamp - anterior) / 1e9f
        anterior = e.timestamp
        val v = e.values
        val velocidad = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])   // rad/s

        if (grabando >= 0) return
        if (!enTruco) {
            if (velocidad < 6f) return
            enTruco = true
            inicio = e.timestamp
            quieto = 0f
            giro.fill(0f)
        }

        for (i in 0..2) giro[i] += Math.toDegrees(v[i].toDouble()).toFloat() * dt
        quieto = if (velocidad < 2.5f) quieto + dt else 0f
        if (quieto > 0.08f || e.timestamp - inicio > 1_500_000_000L) terminar()
    }

    private fun terminar() {
        enTruco = false
        val eje = (0..2).maxByOrNull { abs(giro[it]) }!!
        val grados = abs(giro[eje])
        if (grados >= 270f) {
            val tipo = when (eje) {
                1 -> if (giro[1] < 0) 0 else 1
                2 -> 2
                else -> 3
            }
            val nombre = nombres[tipo]
            val doble = grados >= 630f
            texto.text = if (doble) "¡Doble $nombre!" else "¡$nombre!"
            puntos += if (doble) 250 else 100
            marcador.text = "Puntos: $puntos"
            sonar(tipo)
        } else {
            texto.text = "Casi... gira más"
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
