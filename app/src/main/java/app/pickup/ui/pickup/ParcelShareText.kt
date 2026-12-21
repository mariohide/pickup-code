package app.pickup.ui.pickup

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import app.pickup.R
import app.pickup.model.PickupMethod

/**
 * 仅普通货架码和快递柜码支持分享取件码；
 * 扫码亮灯（需跳转第三方程序取件）、身份码与其他无取件码的方式除外（spec pickup_list.md §5.1）。
 */
internal fun PickupMethod.canShareCode(): Boolean = when (this) {
    is PickupMethod.ShelfCode -> !scanToLight
    is PickupMethod.LockerCode -> true
    is PickupMethod.IdentityCode, is PickupMethod.Other -> false
}

/** 构造分享文本所需的最小包裹字段 */
data class ShareableParcel(
    val location: String?,
    val phoneTail: String?,
    val pickupMethod: PickupMethod,
)

internal data class ShareTextLabels(
    val locationLine: (String) -> String,
    val codeLine: (String) -> String,
    val phoneTailLine: (String) -> String,
    val phoneTailInline: (String) -> String,
    val numberedCodeLine: (Int, String) -> String,
    val numberedCodeLineWithNote: (Int, String, String) -> String,
    val lockerNumber: (String) -> String,
    val compartment: (String) -> String,
) {
    companion object {
        val Default = ShareTextLabels(
            locationLine = { "取件地点：$it" },
            codeLine = { "取件码：$it" },
            phoneTailLine = { "手机尾号：$it" },
            phoneTailInline = { "尾号 $it" },
            numberedCodeLine = { index, code -> "$index. 取件码：$code" },
            numberedCodeLineWithNote = { index, code, note -> "$index. 取件码：$code（$note）" },
            lockerNumber = { "${it}号柜" },
            compartment = { "${it}格口" },
        )

        fun from(context: Context) = ShareTextLabels(
            locationLine = { context.getString(R.string.share_location_line, it) },
            codeLine = { context.getString(R.string.share_code_line, it) },
            phoneTailLine = { context.getString(R.string.share_phone_tail_line, it) },
            phoneTailInline = { context.getString(R.string.phone_tail, it) },
            numberedCodeLine = { index, code -> context.getString(R.string.share_numbered_code_line, index, code) },
            numberedCodeLineWithNote = { index, code, note ->
                context.getString(R.string.share_numbered_code_line_with_note, index, code, note)
            },
            lockerNumber = { context.getString(R.string.locker_number, it) },
            compartment = { context.getString(R.string.compartment, it) },
        )
    }
}

/**
 * 拼出单件分享取件码的纯文本（spec pickup_list.md §6）：
 * 包含取件地点（快递柜附带柜号、格口）、取件码与手机尾号，不含快递公司，缺失项省略。
 * 不支持分享的取件方式返回 null。
 */
internal fun buildPickupShareText(
    location: String?,
    phoneTail: String?,
    pickupMethod: PickupMethod,
    labels: ShareTextLabels = ShareTextLabels.Default,
): String? {
    val code = pickupMethod.shareableCodeOrNull() ?: return null
    val locationParts = buildList {
        location?.takeIf { it.isNotBlank() }?.let(::add)
        lockerParts(pickupMethod, labels).forEach(::add)
    }
    return buildList {
        if (locationParts.isNotEmpty()) {
            add(labels.locationLine(locationParts.joinToString(" ")))
        }
        add(labels.codeLine(code))
        phoneTail?.takeIf { it.isNotBlank() }?.let { add(labels.phoneTailLine(it)) }
    }.joinToString("\n")
}

internal fun buildPickupShareText(
    parcel: ShareableParcel,
    labels: ShareTextLabels = ShareTextLabels.Default,
): String? = buildPickupShareText(
    location = parcel.location,
    phoneTail = parcel.phoneTail,
    pickupMethod = parcel.pickupMethod,
    labels = labels,
)

/**
 * 拼出同一地点的打包分享纯文本（spec pickup_list.md §6）：
 * - 过滤掉不支持分享的取件方式；0 件返回 null；
 * - 仅 1 件时直接用单件格式；
 * - 2 件及以上时地点只写一次，每件编号成行，附带柜号格口与尾号。
 */
internal fun buildLocationShareText(
    location: String?,
    parcels: List<ShareableParcel>,
    labels: ShareTextLabels = ShareTextLabels.Default,
): String? {
    val shareable = parcels.filter { it.pickupMethod.canShareCode() }
    if (shareable.isEmpty()) return null
    if (shareable.size == 1) {
        val single = shareable.single()
        return buildPickupShareText(
            location = single.location ?: location,
            phoneTail = single.phoneTail,
            pickupMethod = single.pickupMethod,
            labels = labels,
        )
    }
    return buildList {
        location?.takeIf { it.isNotBlank() }?.let { add(labels.locationLine(it)) }
        shareable.forEachIndexed { index, parcel ->
            val code = parcel.pickupMethod.shareableCodeOrNull() ?: return@forEachIndexed
            val notes = buildList {
                val lockerText = lockerParts(parcel.pickupMethod, labels).joinToString(" ")
                if (lockerText.isNotEmpty()) add(lockerText)
                parcel.phoneTail?.takeIf { it.isNotBlank() }?.let { add(labels.phoneTailInline(it)) }
            }
            val line = if (notes.isEmpty()) {
                labels.numberedCodeLine(index + 1, code)
            } else {
                labels.numberedCodeLineWithNote(index + 1, code, notes.joinToString("，"))
            }
            add(line)
        }
    }.joinToString("\n")
}

/**
 * 拼出多地点的打包分享纯文本（spec pickup_list.md §6）：
 * 每个含可分享码的地点各自成段，段间空一行；全部不支持分享时返回 null。
 */
internal fun buildAllLocationsShareText(
    groups: List<Pair<String?, List<ShareableParcel>>>,
    labels: ShareTextLabels = ShareTextLabels.Default,
): String? {
    val sections = groups.mapNotNull { (location, parcels) ->
        buildLocationShareText(location, parcels, labels)
    }
    return sections.takeIf { it.isNotEmpty() }?.joinToString("\n\n")
}

private fun PickupMethod.shareableCodeOrNull(): String? = when (this) {
    is PickupMethod.ShelfCode -> code.takeUnless { scanToLight }
    is PickupMethod.LockerCode -> code
    is PickupMethod.IdentityCode, is PickupMethod.Other -> null
}

private fun lockerParts(method: PickupMethod, labels: ShareTextLabels): List<String> =
    if (method is PickupMethod.LockerCode) {
        buildList {
            method.lockerNumber?.takeIf { it.isNotBlank() }?.let { add(labels.lockerNumber(it)) }
            method.compartment?.takeIf { it.isNotBlank() }?.let { add(labels.compartment(it)) }
        }
    } else {
        emptyList()
    }

internal fun Context.sharePickupText(text: String) {
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    val chooser = Intent.createChooser(sendIntent, getString(R.string.share_pickup_code))
    try {
        startActivity(chooser)
    } catch (_: ActivityNotFoundException) {
        // 极端情况下无可用分享组件，保持静默
    }
}

internal fun Context.sharePickupCode(parcel: ShareableParcel) {
    val text = buildPickupShareText(parcel, ShareTextLabels.from(this)) ?: return
    sharePickupText(text)
}

internal fun Context.shareLocationCodes(location: String?, parcels: List<ShareableParcel>) {
    val text = buildLocationShareText(location, parcels, ShareTextLabels.from(this)) ?: return
    sharePickupText(text)
}

internal fun Context.shareAllLocationCodes(groups: List<Pair<String?, List<ShareableParcel>>>) {
    val text = buildAllLocationsShareText(groups, ShareTextLabels.from(this)) ?: return
    sharePickupText(text)
}
