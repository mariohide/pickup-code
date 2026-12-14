package app.pickup.data

import app.pickup.data.db.ParcelDao
import app.pickup.data.db.toDomain
import app.pickup.model.Parcel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.Instant
import javax.inject.Inject

interface ParcelRepository {
    /**
     * 全部待取包裹（pickedAt 为空）。
     * 读取失败时流以 [android.database.SQLException] 结束。
     */
    fun observePendingParcels(): Flow<List<Parcel>>

    /**
     * 按 [ids] 观察指定包裹，不论当前待取或已取状态（现场取件页冻结范围使用）。
     * 读取失败时流以 [android.database.SQLException] 结束。
     */
    fun observeParcelsByIds(ids: List<Long>): Flow<List<Parcel>>

    /**
     * [since] 之后记为已取的包裹，按取件时间从新到旧排列。
     * 读取失败时流以 [android.database.SQLException] 结束。
     */
    fun observePickedParcels(since: Instant): Flow<List<Parcel>>

    /** @throws android.database.SQLException 写入失败 */
    suspend fun markPickedUp(id: Long, at: Instant)

    /** @throws android.database.SQLException 写入失败 */
    suspend fun markPending(id: Long)

    /**
     * 全部待取的包裹（pickedAt 为空）。
     * 读取失败时抛出 [android.database.SQLException]。
     */
    suspend fun getPendingParcels(): List<Parcel>

    /**
     * 记为已取的件数，含记录页已不显示的 30 天以前的。
     * 读取失败时流以 [android.database.SQLException] 结束。
     */
    fun observePickedCount(): Flow<Int>

    /**
     * 删除全部已取包裹（spec settings §2），返回删除的件数。
     * @throws android.database.SQLException 写入失败
     */
    suspend fun deletePicked(): Int
}

class RoomParcelRepository @Inject constructor(
    private val dao: ParcelDao,
) : ParcelRepository {
    override fun observePendingParcels(): Flow<List<Parcel>> =
        dao.observePending().map { entities -> entities.map { it.toDomain() } }

    override fun observeParcelsByIds(ids: List<Long>): Flow<List<Parcel>> =
        if (ids.isEmpty()) flowOf(emptyList()) else dao.observeByIds(ids).map { entities -> entities.map { it.toDomain() } }

    override fun observePickedParcels(since: Instant): Flow<List<Parcel>> =
        dao.observePickedSince(since.toEpochMilli()).map { entities -> entities.map { it.toDomain() } }

    override suspend fun getPendingParcels(): List<Parcel> =
        dao.pendingParcels().map { it.toDomain() }

    override suspend fun markPickedUp(id: Long, at: Instant) = dao.setPickedAt(id, at.toEpochMilli())

    override suspend fun markPending(id: Long) = dao.setPickedAt(id, null)

    override fun observePickedCount(): Flow<Int> = dao.observePickedCount()

    override suspend fun deletePicked(): Int = dao.deletePicked()
}
