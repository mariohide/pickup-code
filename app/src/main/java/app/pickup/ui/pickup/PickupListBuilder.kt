package app.pickup.ui.pickup

import app.pickup.model.Parcel
import app.pickup.model.ParcelStatus
import app.pickup.model.PickupMethod
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * 把待取包裹按取件地点聚合成首页地点卡片（spec pickup_list.md §3）。
 * - 地点之间按组内最近到件时间从新到旧排序，「未识别地点」排最后；
 * - 组内按到件时间从新到旧，再按 ID 降序。
 */
fun buildPickupListContent(
    pendingParcels: List<Parcel>,
    shareMarkFailedIds: Set<Long>,
    zone: ZoneId,
    today: LocalDate,
): PickupListUiState.Content {
    val pendingOnly = pendingParcels.filter { it.status == ParcelStatus.Pending }
    val locations = pendingOnly
        .groupBy { it.location }
        .map { (location, members) ->
            val sorted = members.sortedWith(compareByDescending<Parcel> { it.arrivedAt }.thenByDescending { it.id })
            val latestInstant = sorted.first().arrivedAt
            val earliestInstant = sorted.last().arrivedAt
            val codeCount = sorted.count {
                it.pickupMethod is PickupMethod.LockerCode ||
                    (it.pickupMethod is PickupMethod.ShelfCode && !it.pickupMethod.scanToLight)
            }
            val scanToLightCount = sorted.count { (it.pickupMethod as? PickupMethod.ShelfCode)?.scanToLight == true }
            val otherCount = sorted.size - codeCount - scanToLightCount

            val single = sorted.singleOrNull()
            val singleLockerPosition = (single?.pickupMethod as? PickupMethod.LockerCode)
                ?.takeIf { !it.lockerNumber.isNullOrBlank() || !it.compartment.isNullOrBlank() }
                ?.let { it.lockerNumber to it.compartment }
            val singleInstruction = when (val method = single?.pickupMethod) {
                is PickupMethod.IdentityCode -> method.instruction
                is PickupMethod.Other -> method.instruction
                else -> null
            }

            val primaryAction = when {
                sorted.size == 1 && scanToLightCount == 1 -> LocationPrimaryAction.OpenCainiao
                sorted.size == 1 && otherCount == 1 -> LocationPrimaryAction.MarkPickedUp
                sorted.size == 1 -> LocationPrimaryAction.ViewCode
                codeCount == 0 && scanToLightCount == 0 -> LocationPrimaryAction.ViewMethods
                else -> LocationPrimaryAction.ViewAllCodes
            }

            val shareable = sorted.filter { it.pickupMethod.canShareCode() }
            val failedInGroup = sorted.map { it.id }.filter { it in shareMarkFailedIds }

            latestInstant to LocationCardUiModel(
                location = location,
                parcelIds = sorted.map { it.id },
                parcelCount = sorted.size,
                earliestArrivedAt = earliestInstant.atZone(zone).toLocalDateTime(),
                latestArrivedAt = latestInstant.atZone(zone).toLocalDateTime(),
                today = today,
                singleLockerPosition = singleLockerPosition,
                singleInstruction = singleInstruction,
                codeCount = codeCount,
                scanToLightCount = scanToLightCount,
                otherCount = otherCount,
                primaryAction = primaryAction,
                shareableParcelIds = shareable.map { it.id },
                shareableParcels = shareable.map {
                    ShareableParcel(
                        location = it.location,
                        phoneTail = it.phoneTail,
                        pickupMethod = it.pickupMethod,
                    )
                },
                shareMarkFailedIds = failedInGroup,
            )
        }
        // 未识别地点排最后；其余按组内最近到件时间，最近的排最上
        .sortedWith(compareBy<Pair<Instant, LocationCardUiModel>> { it.second.location == null }.thenByDescending { it.first })
        .map { it.second }

    return PickupListUiState.Content(
        pendingCount = pendingOnly.size,
        locations = locations,
        canShareAll = locations.any { it.canShare },
    )
}
