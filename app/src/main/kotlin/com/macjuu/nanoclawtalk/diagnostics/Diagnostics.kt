package com.macjuu.nanoclawtalk.diagnostics

/** A snapshot of the facts the Diagnostics screen reports. */
data class DiagnosticsSnapshot(
    val appVersionName: String,
    val appVersionCode: Int,
    val manufacturer: String,
    val model: String,
    val androidRelease: String,
    val sdkInt: Int,
    val supportedAbis: List<String>,
)

/** Plain-text rendering of a snapshot: what the share sheet sends and the screen shows. */
object DiagnosticsFormatter {
    fun format(snapshot: DiagnosticsSnapshot): String =
        buildString {
            appendLine("NanoClaw Talk ${snapshot.appVersionName} (${snapshot.appVersionCode})")
            appendLine("Device: ${snapshot.manufacturer} ${snapshot.model}")
            appendLine("Android ${snapshot.androidRelease} (API ${snapshot.sdkInt})")
            appendLine("ABIs: ${snapshot.supportedAbis.joinToString(", ")}")
        }.trimEnd()
}
