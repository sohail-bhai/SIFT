package com.sohail.sift.domain

/** Risk level for one detected privacy finding. */
enum class PrivacyRisk(val label: String) {
    LOW("Low"),
    MEDIUM("Medium"),
    HIGH("High")
}

/**
 * How much of the supported privacy inspection actually ran.
 * Detected risk is separate from this coverage value.
 */
enum class InspectionCoverage(val label: String) {
    /** Every supported check ran for this format. */
    COMPLETE("Complete"),
    /** Some checks ran, others were skipped or unavailable. */
    PARTIAL("Partial"),
    /** The format cannot be inspected by Sift (for example video metadata). */
    UNAVAILABLE("Unavailable"),
    /** A check was attempted but metadata could not be read. */
    FAILED("Failed"),
    /** A check is still running. Do not treat the file as clean yet. */
    PENDING("Pending")
}

data class PrivacyFinding(
    val title: String,
    val detail: String,
    val severity: PrivacyRisk
)

data class PrivacyReport(
    /** Detected risk from findings. Null when no finding exists and coverage is incomplete. */
    val risk: PrivacyRisk?,
    val coverage: InspectionCoverage,
    val findings: List<PrivacyFinding>,
    /** Honest notes about checks that could not run. Never shown as safe. */
    val limitations: List<String>,
    val summary: String,
    /** True when the item is protected from cleanup. Sharing is still explicit, with a warning. */
    val isProtected: Boolean = false
) {
    val isFullyChecked: Boolean get() = coverage == InspectionCoverage.COMPLETE
}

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
    val isProtected: Boolean = false,
    /** Coverage of the metadata check (EXIF for photos, unsupported for videos). */
    val metadataCoverage: InspectionCoverage = if (isVideo) InspectionCoverage.UNAVAILABLE else InspectionCoverage.COMPLETE,
    /** False when a screenshot exists but its offline text facts were not indexed. */
    val screenshotInspected: Boolean = true
)

/**
 * Deterministic, explainable per-item privacy check. It reports what Sift already knows
 * about a file. It does not scan image pixels, and it does not read video metadata.
 *
 * An uninspected or partly inspected file is never reported as low risk just because no
 * finding was detected.
 */
object PrivacyInspector {

    fun inspect(signals: PrivacySignals): PrivacyReport {
        val findings = ArrayList<PrivacyFinding>()
        val limitations = ArrayList<String>()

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

        val metadataCoverage = if (signals.isVideo) {
            InspectionCoverage.UNAVAILABLE
        } else {
            signals.metadataCoverage
        }
        when (metadataCoverage) {
            InspectionCoverage.COMPLETE -> Unit
            InspectionCoverage.PARTIAL -> limitations.add(
                "Some metadata checks did not finish. Treat unknown tags with care."
            )
            InspectionCoverage.UNAVAILABLE -> {
                if (signals.isVideo) {
                    limitations.add(
                        "Video metadata was not checked. Location, device and time tags are unknown."
                    )
                    limitations.add(
                        "Sift cannot read video tags. Use Share clean copy to re-package the video before sharing."
                    )
                } else {
                    limitations.add(
                        "Metadata inspection is not available for this file format. Tags are unknown."
                    )
                }
            }
            InspectionCoverage.FAILED -> limitations.add(
                "EXIF metadata could not be read. Location, device and date tags are unknown."
            )
            InspectionCoverage.PENDING -> limitations.add(
                "Metadata check is still running. Do not assume this file is clean yet."
            )
        }
        val screenshotCoverage = if (signals.isScreenshot && !signals.screenshotInspected) {
            limitations.add(
                "Screenshot text was not indexed. Links, amounts, codes and dates were not checked."
            )
            InspectionCoverage.PARTIAL
        } else {
            InspectionCoverage.COMPLETE
        }
        val coverage = worstCoverage(metadataCoverage, screenshotCoverage)

        val highOrMedium = findings.count { it.severity != PrivacyRisk.LOW }
        val detectedRisk = when {
            findings.any { it.severity == PrivacyRisk.HIGH } -> PrivacyRisk.HIGH
            findings.any { it.severity == PrivacyRisk.MEDIUM } -> PrivacyRisk.MEDIUM
            findings.isNotEmpty() -> PrivacyRisk.LOW
            else -> null
        }
        val risk = when {
            coverage == InspectionCoverage.COMPLETE -> detectedRisk ?: PrivacyRisk.LOW
            else -> detectedRisk
        }
        val summary = when {
            coverage == InspectionCoverage.PENDING ->
                "Privacy check is still running. This file is not checked yet."
            highOrMedium > 0 && coverage != InspectionCoverage.COMPLETE ->
                "$highOrMedium privacy item${if (highOrMedium > 1) "s" else ""} to review before sharing. " +
                    "Coverage is ${coverage.label.lowercase()}; unknown tags may remain."
            highOrMedium > 0 ->
                "$highOrMedium privacy item${if (highOrMedium > 1) "s" else ""} to review before sharing."
            coverage == InspectionCoverage.FAILED ->
                "Metadata could not be read. Treat this file as unchecked before sharing."
            coverage == InspectionCoverage.UNAVAILABLE ->
                if (signals.isVideo) "Video metadata was not checked. Treat it as unknown."
                else "Metadata was not checked for this format. Treat it as unknown."
            coverage == InspectionCoverage.PARTIAL ->
                "Only part of the privacy check ran. Some metadata is still unknown."
            findings.isNotEmpty() -> "Only low-risk metadata signals found."
            else -> "No privacy signals found in stored metadata."
        }
        return PrivacyReport(
            risk = risk,
            coverage = coverage,
            findings = findings,
            limitations = limitations,
            summary = summary,
            isProtected = signals.isProtected
        )
    }

    private fun worstCoverage(a: InspectionCoverage, b: InspectionCoverage): InspectionCoverage {
        val order = listOf(
            InspectionCoverage.PENDING,
            InspectionCoverage.FAILED,
            InspectionCoverage.UNAVAILABLE,
            InspectionCoverage.PARTIAL,
            InspectionCoverage.COMPLETE
        )
        return order.firstOrNull { it == a || it == b } ?: InspectionCoverage.COMPLETE
    }
}
