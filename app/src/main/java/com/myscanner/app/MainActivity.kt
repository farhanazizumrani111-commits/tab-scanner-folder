package com.myscanner.app

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.IntentCompat
import androidx.core.net.toUri
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult

class MainActivity : ComponentActivity() {
    private val viewModel: ScannerViewModel by viewModels()

    /** True while another screen that we opened is in front, such as the camera or a file picker. */
    private var openedAnotherScreen = false

    /** True while the last page is being taken again. */
    private var replaceLast = false

    /** The choices to use once the user has picked where to save. */
    private var saveName = ""
    private var saveSmall = false

    private val scanLauncher =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                val scanned = GmsDocumentScanningResult.fromActivityResultIntent(result.data)
                viewModel.addScan(scanned?.pages.orEmpty().map { it.imageUri }, replaceLast)
            }
        }

    private val photoLauncher =
        registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { viewModel.addFiles(it) }

    private val pdfLauncher =
        registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { viewModel.addFiles(it) }

    private val readLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(viewModel::readFile) }

    private val placeLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { place ->
            if (place != null) viewModel.saveToPlace(place, saveName, saveSmall)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            addSharedFiles(intent)
        } else {
            saveName = savedInstanceState.getString("saveName", "")
            saveSmall = savedInstanceState.getBoolean("saveSmall")
            replaceLast = savedInstanceState.getBoolean("replaceLast")
        }

        val actions = ScannerActions(
            scan = { startScan(again = false) },
            scanAgain = { startScan(again = true) },
            addPhotos = {
                launch {
                    photoLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
            },
            addPdf = { launch { pdfLauncher.launch(arrayOf("application/pdf")) } },
            choosePlace = { name, small ->
                saveName = name
                saveSmall = small
                launch { placeLauncher.launch("${ScanLibrary.safeName(name)}.pdf") }
            },
            share = ::sharePdf,
            readPdf = { launch { readLauncher.launch(arrayOf("application/pdf")) } },
            allowUpdates = {
                launch {
                    startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:$packageName".toUri()))
                }
            },
        )
        setContent {
            ScannerTheme { ScannerApp(viewModel, actions) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        addSharedFiles(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("saveName", saveName)
        outState.putBoolean("saveSmall", saveSmall)
        outState.putBoolean("replaceLast", replaceLast)
    }

    override fun onResume() {
        super.onResume()
        openedAnotherScreen = false
        viewModel.waitForCamera(false)
        viewModel.refreshUpdatePermission()
    }

    override fun onStop() {
        super.onStop()
        viewModel.waitForCamera(false)
        if (!openedAnotherScreen && !isChangingConfigurations) viewModel.appHidden()
    }

    private fun startScan(again: Boolean) {
        replaceLast = again
        viewModel.waitForCamera(true)
        val options = GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true)
            // One page at a time. The app then asks in large letters whether there is another page.
            .setPageLimit(1)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
            // Finds the paper, cuts it out and straightens it. The fuller modes also improve the picture on their own,
            // which makes pale writing fade, so PageCleaner does that part.
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_BASE)
            .build()

        GmsDocumentScanning.getClient(options).getStartScanIntent(this)
            .addOnSuccessListener { sender ->
                launch { scanLauncher.launch(IntentSenderRequest.Builder(sender).build()) }
            }
            .addOnFailureListener {
                viewModel.waitForCamera(false)
                viewModel.showMessage("The scanner is not ready. Check your internet connection and try again.")
            }
    }

    private fun addSharedFiles(intent: Intent) {
        // Opening the app again from the recent apps list repeats the old intent.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        if (intent.action == Intent.ACTION_VIEW) {
            intent.data?.takeIf { it.scheme == "content" }?.let(viewModel::readFile)
            return
        }
        val uris = when (intent.action) {
            Intent.ACTION_SEND ->
                listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE ->
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> emptyList()
        }
        // Only accept content shared by other apps, never raw file paths.
        viewModel.addFiles(uris.filter { it.scheme == "content" })
    }

    private fun sharePdf(pdf: Uri) = launch {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, pdf)
            clipData = ClipData.newRawUri(null, pdf)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(send, null))
    }

    private fun launch(open: () -> Unit) {
        openedAnotherScreen = true
        try {
            open()
        } catch (_: ActivityNotFoundException) {
            openedAnotherScreen = false
            viewModel.waitForCamera(false)
            viewModel.showMessage("No app on this device can do that.")
        }
    }
}
