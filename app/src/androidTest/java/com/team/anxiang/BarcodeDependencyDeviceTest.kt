package com.team.anxiang

import android.graphics.Bitmap
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

/** P0 compatibility smoke test; product detection remains a P4 task. */
class BarcodeDependencyDeviceTest {
    @Test fun bundledScannerCanProcessBlankBitmapWithoutDecodedContent() {
        val bitmap = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(0xFFFFFFFF.toInt())
        val scanner = BarcodeScanning.getClient(BarcodeScannerOptions.Builder().enableAllPotentialBarcodes().build())
        val task = scanner.process(InputImage.fromBitmap(bitmap, 0))
        try {
            assertTrue(Tasks.await(task, 30, TimeUnit.SECONDS).isEmpty())
        } finally {
            // A timed-out waiter must not release pixels still owned by a native task.
            task.addOnCompleteListener { scanner.close(); bitmap.recycle() }
        }
    }
}
