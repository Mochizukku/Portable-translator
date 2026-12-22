package com.example.portable_translator

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel

class MainActivity : FlutterActivity() {
    companion object {
        const val CHANNEL = "com.example.portable_translator/overlay"
        private const val REQUEST_CODE_MEDIA_PROJECTION = 4102
    }

    private var pendingStartResult: MethodChannel.Result? = null
    private var pendingProfileJson: String? = null

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, CHANNEL)
            .setMethodCallHandler { call, result -> handleMethodCall(call, result) }
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_CODE_MEDIA_PROJECTION) return

        val callback = pendingStartResult
        val profileJson = pendingProfileJson ?: "{}"
        pendingStartResult = null
        pendingProfileJson = null

        if (resultCode == Activity.RESULT_OK && data != null) {
            val serviceIntent = Intent(this, OverlayService::class.java).apply {
                action = OverlayService.ACTION_START
                putExtra(OverlayService.EXTRA_PROFILE_JSON, profileJson)
                putExtra(OverlayService.EXTRA_PROJECTION_RESULT_CODE, resultCode)
                putExtra(OverlayService.EXTRA_PROJECTION_DATA, data)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent)
            } else {
                startService(serviceIntent)
            }
            callback?.success(true)
        } else {
            callback?.error(
                "PROJECTION_DENIED",
                "Screen capture permission was denied",
                null
            )
        }
    }

    private fun handleMethodCall(call: MethodCall, result: MethodChannel.Result) {
        when (call.method) {
            "hasOverlayPermission" -> {
                val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
                    Settings.canDrawOverlays(this)
                result.success(granted)
            }
            "requestOverlayPermission" -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
                    !Settings.canDrawOverlays(this)
                ) {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                    startActivity(intent)
                }
                result.success(null)
            }
            "listInstalledApps" -> {
                val launcherIntent = Intent(Intent.ACTION_MAIN, null).apply {
                    addCategory(Intent.CATEGORY_LAUNCHER)
                }
                val apps = packageManager.queryIntentActivities(launcherIntent, 0)
                    .filter { it.activityInfo.packageName != packageName }
                    .map { info ->
                        mapOf(
                            "packageName" to info.activityInfo.packageName,
                            "appName" to info.loadLabel(packageManager).toString()
                        )
                    }
                    .distinctBy { it["packageName"] }
                    .sortedBy { it["appName"]?.lowercase() }
                result.success(apps)
            }
            "launchGame" -> {
                val targetPackage = call.argument<String>("packageName")
                if (targetPackage.isNullOrBlank()) {
                    result.error("INVALID_ARGS", "packageName is required", null)
                    return
                }
                val launchIntent = packageManager.getLaunchIntentForPackage(targetPackage)
                if (launchIntent == null) {
                    result.error("NOT_FOUND", "No launch intent for $targetPackage", null)
                    return
                }
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(launchIntent)
                result.success(true)
            }
            "startOverlay" -> {
                val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
                    Settings.canDrawOverlays(this)
                if (!granted) {
                    result.error("PERMISSION_DENIED", "Overlay permission not granted", null)
                    return
                }
                val profileJson = call.argument<String>("profileJson")
                if (profileJson.isNullOrBlank()) {
                    result.error("INVALID_ARGS", "profileJson is required", null)
                    return
                }
                if (OverlayService.isRunning) {
                    val updateIntent = Intent(this, OverlayService::class.java).apply {
                        action = OverlayService.ACTION_UPDATE_PROFILE
                        putExtra(OverlayService.EXTRA_PROFILE_JSON, profileJson)
                    }
                    startService(updateIntent)
                    result.success(true)
                    return
                }
                val projectionManager =
                    getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                pendingStartResult = result
                pendingProfileJson = profileJson
                @Suppress("DEPRECATION")
                startActivityForResult(
                    projectionManager.createScreenCaptureIntent(),
                    REQUEST_CODE_MEDIA_PROJECTION
                )
            }
            "stopOverlay" -> {
                stopService(Intent(this, OverlayService::class.java))
                result.success(true)
            }
            "updateProfile" -> {
                if (!OverlayService.isRunning) {
                    result.success(false)
                    return
                }
                val profileJson = call.argument<String>("profileJson")
                if (profileJson.isNullOrBlank()) {
                    result.error("INVALID_ARGS", "profileJson is required", null)
                    return
                }
                val serviceIntent = Intent(this, OverlayService::class.java).apply {
                    action = OverlayService.ACTION_UPDATE_PROFILE
                    putExtra(OverlayService.EXTRA_PROFILE_JSON, profileJson)
                }
                startService(serviceIntent)
                result.success(true)
            }
            "isOverlayRunning" -> result.success(OverlayService.isRunning)
            "getFilesDir" -> result.success(filesDir.absolutePath)
            else -> result.notImplemented()
        }
    }
}
