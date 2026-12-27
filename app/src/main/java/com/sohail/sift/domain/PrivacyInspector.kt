package com.sohail.sift.domain

/** Risk level for one privacy finding. */
enum class PrivacyRisk(val label: String) {
    LOW("Low"),
    MEDIUM("Medium"),
    HIGH("High")
}

data class PrivacyFinding(
    val title: String,
    val detail: String,
    val severity: PrivacyRisk
)

data class PrivacyReport(
    val risk: PrivacyRisk,
    val findings: List<PrivacyFinding>,
    val summary: String
)

/**
 * Plain inputs for one privacy check. The caller gathers them from local state:
 * EXIF presence flags, stored screenshot facts (never raw text or OTP digits),
 * folder classification, cached digest groups and protection state.
 */
data class PrivacySignals(
    val isVideo: Boolean = false,
    val hasLocationTag: Boolean = false,
    val cameraModel: String? = null,
    val isScreenshot: Boolean = false,
    val containsOtpCode: Boolean = false,
    val urlCount: Int = 0,
    val amountCount: Int = 0,
    val hasMerchant: Boolean = false,
    val hasExpiry: Boolean = false,
    val referenceCodeCount: Int = 0,
    val isChatOrDownloadCopy: Boolean = false,
    val exactCopyCount: Int = 0,
    val isProtected: Boolean = false
)

/**
 * Deterministic, explainable per-item privacy check. It reports what Sift already knows
 * about a file. It does not scan image pixels, and it does not read video metadata.
 */
object PrivacyInspector {

    fun inspect(signals: PrivacySignals): PrivacyReport {
        val findings = ArrayList<PrivacyFinding>()

        if (signals.hasLocationTag) {
            findings.add(
                PrivacyFinding(
                    title = "GPS location in file",
                    detail = "EXIF has location tags. Share a clean copy to remove them.",
                    severity = PrivacyRisk.HIGH
                )
            )
        }
        if (signals.containsOtpCode) {
            findings.add(
                PrivacyFinding(
                    title = "Verification code screenshot",
                    detail = "Contains a one-time code. Raw digits are never stored.",
                    severity = PrivacyRisk.HIGH
                )
            )
        }
        if (signals.urlCount > 0) {
            findings.add(
                PrivacyFinding(
                    title = if (signals.urlCount == 1) "1 link stored" else "${signals.urlCount} links stored",
                    detail = "Links found in the screenshot are kept as local facts.",
                    severity = PrivacyRisk.MEDIUM
                )
            )
        }
        if (signals.amountCount > 0 || signals.hasMerchant) {
            val parts = ArrayList<String>()
            if (signals.amountCount > 0) parts.add("${signals.amountCount} amount(s)")
            if (signals.hasMerchant) parts.add("merchant name")
            findings.add(
                PrivacyFinding(
                    title = "Payment details stored",
                    detail = "${parts.joinToString(" and ")} kept as local facts. No raw text.",
                    severity = PrivacyRisk.MEDIUM
                )
            )
        }
        if (signals.isChatOrDownloadCopy) {
            findings.add(
                PrivacyFinding(
                    title = "Chat or download copy",
                    detail = "Saved from a chat or download folder. The sender's app may still hold a copy.",
                    severity = PrivacyRisk.MEDIUM
                )
            )
        }
        if (signals.referenceCodeCount > 0) {
            findings.add(
                PrivacyFinding(
                    title = if (signals.referenceCodeCount == 1) "1 reference code stored" else "${signals.referenceCodeCount} reference codes stored",
                    detail = "Order, booking or payment references are kept as local facts.",
                    severity = PrivacyRisk.LOW
                )
            )
        }
        if (signals.hasExpiry) {
            findings.add(
                PrivacyFinding(
                    title = "Date or expiry stored",
                    detail = "A date or expiry from the screenshot is kept as a local fact.",
                    severity = PrivacyRisk.LOW
                )
            )
        }
        if (signals.exactCopyCount > 0) {
            findings.add(
                PrivacyFinding(
                    title = if (signals.exactCopyCount == 1) "1 identical copy in gallery" else "${signals.exactCopyCount} identical copies in gallery",
                    detail = "Same bytes exist more than once. Removing a copy lowers exposure.",
                    severity = PrivacyRisk.LOW
                )
            )
        }
        if (!signals.cameraModel.isNullOrBlank()) {
            findings.add(
                PrivacyFinding(
                    title = "Device model in file",
                    detail = "Camera model (${signals.cameraModel}) is in EXIF. A clean copy removes it.",
                    severity = PrivacyRisk.LOW
                )
            )
        }
        if (signals.isVideo) {
            findings.add(
                PrivacyFinding(
                    title = "Video metadata not checked",
                    detail = "Sift does not read video metadata. A clean copy re-packages the video without location, device or time tags.",
                    severity = PrivacyRisk.LOW
                )
            )
        }

        val risk = when {
            findings.any { it.severity == PrivacyRisk.HIGH } -> PrivacyRisk.HIGH
            findings.any { it.severity == PrivacyRisk.MEDIUM } -> PrivacyRisk.MEDIUM
            else -> PrivacyRisk.LOW
        }
        val highOrMedium = findings.count { it.severity != PrivacyRisk.LOW }
        val summary = when {
            highOrMedium > 0 -> "$highOrMedium privacy item${if (highOrMedium > 1) "s" else ""} to review before sharing."
            findings.isNotEmpty() -> "Only low-risk metadata signals found."
            else -> "No privacy signals found in stored metadata."
        }
        return PrivacyReport(risk = risk, findings = findings, summary = summary)
    }
}
