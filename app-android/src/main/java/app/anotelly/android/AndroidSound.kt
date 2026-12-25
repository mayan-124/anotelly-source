package app.anotelly.android

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import app.anotelly.core.model.audio.Sound
import app.anotelly.core.ui.SoundDevices
import app.anotelly.core.ui.SoundException
import app.anotelly.core.ui.SoundIn
import app.anotelly.core.ui.SoundOut
import java.util.concurrent.atomic.AtomicInteger

/** Microphone and speaker on Android. [ask] shows the system's permission question. */
class AndroidSound(private val context: Context, private val ask: suspend () -> Boolean) : SoundDevices {
    @Volatile override var interrupted: (() -> Unit)? = null

    override suspend fun allowed() = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED || ask()

    @SuppressLint("MissingPermission") // allowed() is asked first
    override fun microphone(): SoundIn {
        val least = AudioRecord.getMinBufferSize(Sound.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        // VOICE_RECOGNITION keeps a lecturer at the far end of a room audible; MIC would turn the level down after a loud noise.
        val rec = runCatching { AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, Sound.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(least, Sound.RATE * 2)) }.getOrNull()
        if (rec == null || rec.state != AudioRecord.STATE_INITIALIZED) { rec?.release(); throw SoundException("The microphone is in use by another app.") }
        RecordingService.start(context)
        try { rec.startRecording() } catch (e: IllegalStateException) { rec.release(); RecordingService.stop(context); throw SoundException("The microphone is in use by another app.") }
        return object : SoundIn {
            @Volatile override var silenced = false
            // Android gives a second app silence, not an error, while a call or another recorder has the microphone.
            private val watch: AudioManager.AudioRecordingCallback? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) object : AudioManager.AudioRecordingCallback() {
                override fun onRecordingConfigChanged(configs: List<AudioRecordingConfiguration>) { silenced = configs.any { it.clientAudioSessionId == rec.audioSessionId && it.isClientSilenced } }
            }.also { rec.registerAudioRecordingCallback(Runnable::run, it) } else null
            override fun read(into: ShortArray): Int = rec.read(into, 0, into.size).let { if (it < 0) -1 else it }
            override fun close() {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) watch?.let { w -> runCatching { rec.unregisterAudioRecordingCallback(w) } }
                runCatching { rec.stop() }; rec.release(); RecordingService.stop(context)
            }
        }
    }

    override fun speaker(): SoundOut {
        val least = AudioTrack.getMinBufferSize(Sound.RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val speech = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        val track = AudioTrack.Builder()
            .setAudioAttributes(speech)
            .setAudioFormat(AudioFormat.Builder().setSampleRate(Sound.RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(maxOf(least, Sound.RATE / 2)).build()
        if (track.state != AudioTrack.STATE_INITIALIZED) { track.release(); throw SoundException("The speaker could not be opened.") }
        // Other apps' music stops while a recording plays; a call or pulled-out headphones pause it.
        val manager = context.getSystemService(AudioManager::class.java)
        val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(speech).setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener { if (it < 0) interrupted?.invoke() }.build()
        manager.requestAudioFocus(focus)
        val unplugged = object : BroadcastReceiver() { override fun onReceive(c: Context?, i: Intent?) { interrupted?.invoke() } }
        context.registerReceiver(unplugged, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        track.play()
        return object : SoundOut {
            override fun write(pcm: ShortArray, n: Int) { track.write(pcm, 0, n) }
            override fun close(drain: Boolean) {
                runCatching { if (drain) track.stop() else { track.pause(); track.flush() } }; track.release()
                runCatching { context.unregisterReceiver(unplugged) }; manager.abandonAudioFocusRequest(focus)
            }
        }
    }
}

/** Keeps a recording going with the screen off, with the notice Android asks for. */
class RecordingService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.channel_recording), NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_quick_note).setContentTitle(getString(R.string.recording_now)).setContentIntent(open).setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE) else startForeground(ID, n)
        up = true
        // Recording was over before the service got here.
        if (running.get() == 0) stopSelf()
        return START_NOT_STICKY
    }

    override fun onDestroy() { up = false; super.onDestroy() }

    companion object {
        private const val CHANNEL = "recording"
        private const val ID = 41
        /** While a lost microphone is opened again there are two for a moment; the notice goes with the last one. */
        private val running = AtomicInteger()
        fun start(c: Context) { if (running.getAndIncrement() == 0) runCatching { c.startForegroundService(Intent(c, RecordingService::class.java)) } }
        /** The notice is up. Stopping a service before it has shown its notice ends the app, so until then it is left to stop itself. */
        @Volatile private var up = false
        fun stop(c: Context) { if (running.decrementAndGet() == 0 && up) runCatching { c.stopService(Intent(c, RecordingService::class.java)) } }
    }
}
