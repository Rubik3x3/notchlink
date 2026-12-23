// Scans a document for the Mac: takes a photo of each page with the phone's camera app and sends them together. The Mac
// finds the sheet in each photo and makes the PDF (Scan.swift). Opened from the home screen or when the Mac asks for it.
package ar.talarico.notchlink

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class ScanActivity : ComponentActivity() {
    private val folder by lazy { File(cacheDir, "scans") }
    private val pages = mutableStateListOf<File>()
    /** The photo the camera app is taking now. */
    private var taking: File? = null
    private var sending by mutableStateOf(false)
    private var error by mutableStateOf<String?>(null)

    private val camera = registerForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        val photo = taking ?: return@registerForActivityResult
        taking = null
        if (taken && photo.length() > 0) pages += photo else photo.delete()
        if (pages.isEmpty()) finish()
    }
    private val askForCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) takePhoto() else giveUp(R.string.pair_camera_title)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        NotchLink.init(this)
        NotchLinkService.start(this)
        setContent { NotchTheme(dark = true) { Screen() } }
        if (savedInstanceState != null) {
            // The system often closes this screen to make room for the camera: pick up where it was.
            pages += savedInstanceState.getStringArrayList("pages").orEmpty().map(::File).filter(File::exists)
            taking = savedInstanceState.getString("taking")?.let(::File)
        } else {
            folder.deleteRecursively()  // what an earlier scan left
            // An app that declares the camera permission needs it even to open the camera app.
            if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) takePhoto()
            else askForCamera.launch(Manifest.permission.CAMERA)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList("pages", ArrayList(pages.map(File::getPath)))
        outState.putString("taking", taking?.path)
    }

    override fun onStart() {
        super.onStart()
        NotchLink.setVisible(true)
    }

    override fun onStop() {
        NotchLink.setVisible(false)
        super.onStop()
    }

    private fun takePhoto() {
        error = null
        folder.mkdirs()
        // The Mac orders the pages by name, so the names must sort in the order they were taken.
        val photo = File(folder, "scan-${System.currentTimeMillis()}.jpg")
        taking = photo
        try {
            camera.launch(FileProvider.getUriForFile(this, "$packageName.scans", photo))
        } catch (_: ActivityNotFoundException) {
            giveUp(R.string.banner_no_app)
        }
    }

    private fun giveUp(reason: Int) {
        Toast.makeText(this, reason, Toast.LENGTH_LONG).show()
        finish()
    }

    private fun send() {
        val mac = NotchLink.trustedMac()
        if (mac == null) {
            error = getString(R.string.clipboard_mac_not_found)
            return
        }
        val files = pages.map {
            Outgoing(FileInfo(UUID.randomUUID().toString(), it.name, it.length(), "image/jpeg", scan = true), Uri.fromFile(it))
        }
        sending = NotchLink.send(files, mac)
        error = if (sending) null else getString(R.string.error_busy, mac.info.alias)
    }

    @Composable
    private fun Screen() {
        val c = LocalColors.current
        val transfer = NotchLink.transfer
        // The pages stay here until the Mac has them, so a failed send can be tried again.
        LaunchedEffect(transfer?.phase) {
            if (!sending) return@LaunchedEffect
            when (transfer?.phase) {
                Phase.Done -> finish()
                Phase.Failed -> {
                    sending = false
                    error = transfer.message
                }
                else -> Unit
            }
        }
        Column(
            Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding().padding(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.align(Alignment.Start).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundButton(Icons.Rounded.Close, stringResource(R.string.close), size = 44.dp) { finish() }
                Text(stringResource(R.string.row_scan), style = Type.title, color = c.label, modifier = Modifier.padding(start = 16.dp))
            }
            val scroll = rememberScrollState()
            LaunchedEffect(scroll.maxValue) { scroll.animateScrollTo(scroll.maxValue) }  // show the page just added
            Row(
                Modifier.weight(1f).horizontalScroll(scroll).padding(horizontal = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                pages.forEach { Page(it) }
            }
            val message = error ?: if (sending) stringResource(R.string.device_sending) else null
            if (message != null) Text(message, style = Type.subhead, color = if (error != null) c.orange else c.secondary)
            if (!sending) {
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PillButton(stringResource(R.string.scan_add_page), onClick = ::takePhoto)
                    if (pages.isNotEmpty()) PillButton(stringResource(R.string.scan_send), primary = true, onClick = ::send)
                }
            }
        }
    }

    @Composable
    private fun Page(photo: File) {
        val preview by produceState<Bitmap?>(null, photo) {
            value = withContext(Dispatchers.IO) {
                // ImageDecoder also turns the photo the right way up.
                runCatching {
                    ImageDecoder.decodeBitmap(ImageDecoder.createSource(photo)) { decoder, info, _ ->
                        decoder.setTargetSampleSize(maxOf(1, info.size.width / 900))
                    }
                }.getOrNull()
            }
        }
        Box(Modifier.fillMaxHeight(0.9f).aspectRatio(0.75f).clip(RoundedCornerShape(20.dp)).background(LocalColors.current.fill)) {
            preview?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            if (!sending) {
                Box(Modifier.align(Alignment.TopEnd).padding(10.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color.Black.copy(alpha = 0.6f))) {
                    RoundButton(Icons.Rounded.Close, stringResource(R.string.scan_remove_page), size = 40.dp) {
                        pages -= photo
                        photo.delete()
                    }
                }
            }
        }
    }
}
