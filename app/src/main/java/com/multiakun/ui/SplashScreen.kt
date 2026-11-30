package com.multiakun.ui

import android.content.Context
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.multiakun.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

private const val MAX_SPLASH_MS = 15_000L
private const val POLL_MS = 100L

/**
 * Video pembuka dengan indikator pemuatan halaman yang sebenarnya. Selesai saat
 * video habis dan halaman siap (atau offline). Ketuk untuk melewati.
 */
@Composable
fun SplashScreen(loadProgress: () -> Int, offline: Boolean, onDone: () -> Unit) {
    val done by rememberUpdatedState(onDone)
    val isOffline by rememberUpdatedState(offline)
    var videoDone by remember { mutableStateOf(false) }
    var progress by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        // Batas waktu agar tidak tertahan pada jaringan lambat.
        withTimeoutOrNull(MAX_SPLASH_MS) {
            while (true) {
                val current = loadProgress()
                // Sebelum video selesai, 100% bisa berarti pemuatan belum dimulai.
                progress = if (videoDone) current else current.coerceAtMost(99)
                if (videoDone && (current >= 100 || isOffline)) break
                delay(POLL_MS)
            }
        }
        done()
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(colorResource(R.color.ic_launcher_background))
            .clickable { done() },
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { videoView(it) { videoDone = true } },
        )
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 64.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                stringResource(R.string.app_name),
                color = Color.White,
                style = MaterialTheme.typography.headlineMedium,
            )
            LinearProgressIndicator(
                progress = { progress / 100f },
                modifier = Modifier.width(200.dp),
                color = Color.White,
                trackColor = Color.White.copy(alpha = 0.3f),
            )
            Text(
                stringResource(R.string.splash_loading, progress),
                color = Color.White,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

private fun videoView(context: Context, onEnd: () -> Unit) = TextureView(context).apply {
    isOpaque = false
    val view = this
    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
        private var player: MediaPlayer? = null

        override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
            val surface = Surface(texture)
            val media = MediaPlayer()
            player = media
            runCatching {
                media.setDataSource(
                    context,
                    Uri.parse("android.resource://${context.packageName}/${R.raw.splash}"),
                )
                media.setSurface(surface)
                media.setOnVideoSizeChangedListener { _, w, h -> view.centerCrop(w, h) }
                media.setOnPreparedListener { it.start() }
                media.setOnCompletionListener { onEnd() }
                media.setOnErrorListener { _, _, _ ->
                    onEnd()
                    true
                }
                media.prepareAsync()
            }.onFailure { onEnd() }
        }

        override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit

        override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
            player?.release()
            player = null
            return true
        }

        override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
    }
}

private fun TextureView.centerCrop(videoWidth: Int, videoHeight: Int) {
    if (width == 0 || height == 0 || videoWidth == 0 || videoHeight == 0) return
    val scale = maxOf(width.toFloat() / videoWidth, height.toFloat() / videoHeight)
    setTransform(
        Matrix().apply {
            setScale(
                videoWidth * scale / width,
                videoHeight * scale / height,
                width / 2f,
                height / 2f,
            )
        },
    )
}
