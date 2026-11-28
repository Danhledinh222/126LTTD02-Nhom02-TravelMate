package com.example.travelmate.data.repository

import android.content.Context
import com.example.travelmate.TravelMateApplication
import com.example.travelmate.data.local.database.TravelMateDatabase
import com.example.travelmate.data.local.entity.AdminCategoryEntity
import com.example.travelmate.data.local.entity.AdminDestinationEntity
import com.example.travelmate.data.local.entity.AdminReviewEntity
import com.example.travelmate.data.local.entity.AdminSeedMarkerEntity
import com.example.travelmate.data.local.entity.AdminUserEntity
import com.example.travelmate.data.local.seed.AdminSeed
import com.example.travelmate.data.mapper.RoomMappers
import com.example.travelmate.domain.model.AdminCategory
import com.example.travelmate.domain.model.AdminDestination
import com.example.travelmate.domain.model.AdminReview
import com.example.travelmate.domain.model.AdminUser
import java.util.concurrent.Callable

/** Kho dữ liệu quản trị minh họa lưu trên Room; tách biệt hoàn toàn với danh mục người dùng và xác thực thật. */
class AdminRepository(
    context: Context,
    private val database: TravelMateDatabase,
    private val tripRepository: TripRepository
) {
    constructor(context: Context) : this(
        context.applicationContext,
        TravelMateDatabase.getInstance(context.applicationContext),
        TripRepository.from(context.applicationContext)
    )

    private val appContext = context.applicationContext
    private val adminDao = database.adminDao()

    /** Khôi phục toàn bộ dữ liệu minh họa quản trị về trạng thái mặc định trong một giao dịch. */
    fun reset() {
        tripRepository.runOnIo {
            synchronized(seedLock) {
                database.runInTransaction {
                    seedInsideTransaction()
                }
            }
        }
    }

    // Thao tác thêm, đọc, sửa, xóa địa điểm
    fun getDestinations(): List<AdminDestination> = withAdmin {
        adminDao.getDestinations().map(::toDomain)
    }

    fun getDestinationById(id: String): AdminDestination? {
        if (id.isBlank()) return null
        return withAdmin {
            adminDao.findDestination(id)?.let(::toDomain)
        }
    }

    fun saveDestination(item: AdminDestination) {
        if (item.id.isBlank()) return
        withAdmin {
            database.runInTransaction {
                val existing = adminDao.findDestination(item.id)
                val sortOrder = existing?.sortOrder ?: ((adminDao.minDestinationSortOrder() ?: 0L) - 1L)
                val catalogId = existing?.catalogId ?: AdminSeed.catalogId(item.id)
                adminDao.upsertDestination(toEntity(item, sortOrder, catalogId))
            }
        }
    }

    fun deleteDestination(id: String) {
        if (id.isBlank()) return
        withAdmin {
            adminDao.deleteDestination(id)
        }
    }

    // Thao tác thêm, đọc, sửa, xóa danh mục
    fun getCategories(): List<AdminCategory> = withAdmin {
        val destinations = adminDao.getDestinations()
        adminDao.getCategories().map { category ->
            toDomain(category, countDestinations(destinations, category.name))
        }
    }

    fun getCategoryById(id: String): AdminCategory? {
        if (id.isBlank()) return null
        return withAdmin {
            val category = adminDao.findCategory(id) ?: return@withAdmin null
            val count = countDestinations(adminDao.getDestinations(), category.name)
            toDomain(category, count)
        }
    }

    fun saveCategory(item: AdminCategory) {
        if (item.id.isBlank()) return
        withAdmin {
            database.runInTransaction {
                val existing = adminDao.findCategory(item.id)
                if (existing != null && existing.name != item.name) {
                    adminDao.renameDestinationCategory(existing.name, item.name)
                }
                val sortOrder = existing?.sortOrder ?: ((adminDao.maxCategorySortOrder() ?: -1L) + 1L)
                adminDao.upsertCategory(toEntity(item, sortOrder))
            }
        }
    }

    fun deleteCategory(id: String): Boolean {
        if (id.isBlank()) return false
        return withAdmin {
            database.runInTransaction(Callable {
                val cat = adminDao.findCategory(id) ?: return@Callable false
                val count = countDestinations(adminDao.getDestinations(), cat.name)
                if (count > 0) return@Callable false
                adminDao.deleteCategory(id)
                true
            })
        }
    }

    // Thao tác thêm, đọc, sửa, xóa người dùng
    fun getUsers(): List<AdminUser> = withAdmin {
        adminDao.getUsers().map(::toDomain)
    }

    fun getUserById(id: String): AdminUser? {
        if (id.isBlank()) return null
        return withAdmin {
            adminDao.findUser(id)?.let(::toDomain)
        }
    }

    fun saveUser(item: AdminUser) {
        if (item.id.isBlank()) return
        withAdmin {
            database.runInTransaction {
                val sortOrder = adminDao.findUserSortOrder(item.id) ?: ((adminDao.minUserSortOrder() ?: 0L) - 1L)
                adminDao.upsertUser(toEntity(item, sortOrder))
            }
        }
    }

    fun toggleUserStatus(id: String): String {
        if (id.isBlank()) return STATUS_ACTIVE
        return withAdmin {
            database.runInTransaction(Callable {
                val user = adminDao.findUser(id) ?: return@Callable STATUS_ACTIVE
                val nextStatus = if (user.status == STATUS_ACTIVE) STATUS_LOCKED else STATUS_ACTIVE
                adminDao.upsertUser(user.copy(status = nextStatus))
                nextStatus
            })
        }
    }

    fun deleteUser(id: String) {
        if (id.isBlank()) return
        withAdmin {
            adminDao.deleteUser(id)
        }
    }

    // Thao tác thêm, đọc, sửa, xóa đánh giá
    fun getReviews(): List<AdminReview> = withAdmin {
        adminDao.getReviews().map(::toDomain)
    }

    fun getReviewById(id: String): AdminReview? {
        if (id.isBlank()) return null
        return withAdmin {
            adminDao.findReview(id)?.let(::toDomain)
        }
    }

    fun markReviewValid(id: String) {
        if (id.isBlank()) return
        withAdmin {
            adminDao.updateReviewStatus(id, REVIEW_VALID, null)
        }
    }

    fun hideReview(id: String) {
        if (id.isBlank()) return
        withAdmin {
            adminDao.setReviewStatus(id, REVIEW_HIDDEN)
        }
    }

    fun deleteReview(id: String) {
        if (id.isBlank()) return
        withAdmin {
            adminDao.deleteReview(id)
        }
    }

    // Thống kê bảng điều khiển
    fun getAccountGrowth(): List<Pair<String, Int>> = AdminSeed.accountGrowth()

    fun getCategoryDistribution(): List<Pair<String, Int>> =
        getCategories().map { it.name to it.destinationCount }

    fun getPendingReviewCount(): Int = withAdmin {
        adminDao.countReviewsByStatus(REVIEW_REPORTED)
    }

    fun getActiveUserCount(): Int = withAdmin {
        adminDao.countUsersByStatus(STATUS_ACTIVE)
    }

    fun getLockedUserCount(): Int = withAdmin {
        adminDao.countUsersByStatus(STATUS_LOCKED)
    }

    private fun <T> withAdmin(block: () -> T): T = tripRepository.runOnIo {
        ensureSeeded()
        block()
    }

    /** Chỉ khởi tạo dữ liệu mẫu một lần khi chưa có dấu mốc; giữ nguyên trạng thái rỗng nếu đã xóa hết. */
    private fun ensureSeeded() {
        if (adminDao.findSeedMarker(SEED_MARKER_ID) != null) return
        synchronized(seedLock) {
            if (adminDao.findSeedMarker(SEED_MARKER_ID) != null) return
            database.runInTransaction {
                if (adminDao.findSeedMarker(SEED_MARKER_ID) != null) return@runInTransaction
                seedInsideTransaction()
            }
        }
    }

    private fun seedInsideTransaction() {
        val destinations = AdminSeed.destinations().mapIndexed { index, item ->
            toEntity(item, index.toLong(), AdminSeed.catalogId(item.id))
        }
        val categories = AdminSeed.categories().mapIndexed { index, item ->
            toEntity(item, index.toLong())
        }
        val users = AdminSeed.users().mapIndexed { index, item ->
            toEntity(item, index.toLong())
        }
        val reviews = AdminSeed.reviews().mapIndexed { index, item ->
            toEntity(item, index.toLong())
        }
        val marker = AdminSeedMarkerEntity(SEED_MARKER_ID, System.currentTimeMillis())
        adminDao.replaceAllSeedData(destinations, categories, users, reviews, marker)
    }

    private fun countDestinations(destinations: List<AdminDestinationEntity>, categoryName: String): Int =
        destinations.count { it.category.equals(categoryName, ignoreCase = true) }

    private fun toDomain(entity: AdminDestinationEntity): AdminDestination = AdminDestination(
        id = entity.id,
        name = entity.name,
        city = entity.city,
        category = entity.category,
        rating = entity.rating,
        price = entity.price,
        isFeaturedHome = entity.isFeaturedHome,
        description = entity.description,
        address = entity.address,
        latitude = entity.latitude,
        longitude = entity.longitude,
        imageRes = RoomMappers.resolveDrawableId(appContext, 0, entity.imageName)
    )

    private fun toEntity(item: AdminDestination, sortOrder: Long, catalogId: String?): AdminDestinationEntity =
        AdminDestinationEntity(
            id = item.id,
            name = item.name,
            city = item.city,
            category = item.category,
            rating = item.rating,
            price = item.price,
            isFeaturedHome = item.isFeaturedHome,
            description = item.description,
            address = item.address,
            latitude = item.latitude,
            longitude = item.longitude,
            imageName = RoomMappers.drawableEntryName(appContext, item.imageRes),
            catalogId = catalogId,
            sortOrder = sortOrder
        )

    private fun toDomain(entity: AdminCategoryEntity, destinationCount: Int): AdminCategory = AdminCategory(
        id = entity.id,
        name = entity.name,
        iconType = entity.iconType,
        destinationCount = destinationCount
    )

    private fun toEntity(item: AdminCategory, sortOrder: Long): AdminCategoryEntity = AdminCategoryEntity(
        id = item.id,
        name = item.name,
        iconType = item.iconType,
        sortOrder = sortOrder
    )

    private fun toDomain(entity: AdminUserEntity): AdminUser = AdminUser(
        id = entity.id,
        name = entity.name,
        email = entity.email,
        phone = entity.phone,
        role = entity.role,
        status = entity.status,
        createdAt = entity.createdAt,
        avatarLetters = entity.avatarLetters
    )

    private fun toEntity(item: AdminUser, sortOrder: Long): AdminUserEntity = AdminUserEntity(
        id = item.id,
        name = item.name,
        email = item.email,
        phone = item.phone,
        role = item.role,
        status = item.status,
        createdAt = item.createdAt,
        avatarLetters = item.avatarLetters,
        sortOrder = sortOrder
    )

    private fun toDomain(entity: AdminReviewEntity): AdminReview = AdminReview(
        id = entity.id,
        authorName = entity.authorName,
        date = entity.date,
        destinationName = entity.destinationName,
        rating = entity.rating,
        content = entity.content,
        status = entity.status,
        reportReason = entity.reportReason
    )

    private fun toEntity(item: AdminReview, sortOrder: Long): AdminReviewEntity = AdminReviewEntity(
        id = item.id,
        authorName = item.authorName,
        date = item.date,
        destinationName = item.destinationName,
        rating = item.rating,
        content = item.content,
        status = item.status,
        reportReason = item.reportReason,
        sortOrder = sortOrder
    )

    companion object {
        private const val SEED_MARKER_ID = "admin_seed_v1"
        private const val STATUS_ACTIVE = "Hoạt động"
        private const val STATUS_LOCKED = "Đã khóa"
        private const val REVIEW_VALID = "Hợp lệ"
        private const val REVIEW_REPORTED = "Bị báo cáo"
        private const val REVIEW_HIDDEN = "Đã ẩn"
        private val seedLock = Any()

        fun from(context: Context): AdminRepository {
            val appContext = context.applicationContext
            val app = appContext as? TravelMateApplication
            if (app != null) return app.container.adminRepository
            val database = TravelMateDatabase.getInstance(appContext)
            return AdminRepository(
                context = appContext,
                database = database,
                tripRepository = TripRepository.from(appContext)
            )
        }
    }
}
