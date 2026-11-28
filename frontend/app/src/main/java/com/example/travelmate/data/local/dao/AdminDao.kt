package com.example.travelmate.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.example.travelmate.data.local.entity.AdminCategoryEntity
import com.example.travelmate.data.local.entity.AdminDestinationEntity
import com.example.travelmate.data.local.entity.AdminReviewEntity
import com.example.travelmate.data.local.entity.AdminSeedMarkerEntity
import com.example.travelmate.data.local.entity.AdminUserEntity

/** Truy cập toàn bộ dữ liệu quản trị minh họa trong Room. */
@Dao
interface AdminDao {
    @Query("SELECT * FROM admin_seed_marker WHERE id = :id LIMIT 1")
    fun findSeedMarker(id: String): AdminSeedMarkerEntity?

    @Upsert
    fun upsertSeedMarker(marker: AdminSeedMarkerEntity)

    @Query("DELETE FROM admin_seed_marker")
    fun clearSeedMarker()

    @Query("SELECT * FROM admin_destinations ORDER BY sortOrder ASC")
    fun getDestinations(): List<AdminDestinationEntity>

    @Query("SELECT * FROM admin_destinations WHERE id = :id LIMIT 1")
    fun findDestination(id: String): AdminDestinationEntity?

    @Query("SELECT sortOrder FROM admin_destinations WHERE id = :id LIMIT 1")
    fun findDestinationSortOrder(id: String): Long?

    @Query("SELECT MIN(sortOrder) FROM admin_destinations")
    fun minDestinationSortOrder(): Long?

    @Upsert
    fun upsertDestination(item: AdminDestinationEntity)

    @Upsert
    fun upsertDestinations(items: List<AdminDestinationEntity>)

    @Query("DELETE FROM admin_destinations WHERE id = :id")
    fun deleteDestination(id: String)

    @Query("DELETE FROM admin_destinations")
    fun clearDestinations()

    @Query("UPDATE admin_destinations SET category = :newCategory WHERE category = :oldCategory")
    fun renameDestinationCategory(oldCategory: String, newCategory: String)

    @Query("SELECT * FROM admin_categories ORDER BY sortOrder ASC")
    fun getCategories(): List<AdminCategoryEntity>

    @Query("SELECT * FROM admin_categories WHERE id = :id LIMIT 1")
    fun findCategory(id: String): AdminCategoryEntity?

    @Query("SELECT sortOrder FROM admin_categories WHERE id = :id LIMIT 1")
    fun findCategorySortOrder(id: String): Long?

    @Query("SELECT MAX(sortOrder) FROM admin_categories")
    fun maxCategorySortOrder(): Long?

    @Upsert
    fun upsertCategory(item: AdminCategoryEntity)

    @Upsert
    fun upsertCategories(items: List<AdminCategoryEntity>)

    @Query("DELETE FROM admin_categories WHERE id = :id")
    fun deleteCategory(id: String)

    @Query("DELETE FROM admin_categories")
    fun clearCategories()

    @Query("SELECT * FROM admin_users ORDER BY sortOrder ASC")
    fun getUsers(): List<AdminUserEntity>

    @Query("SELECT * FROM admin_users WHERE id = :id LIMIT 1")
    fun findUser(id: String): AdminUserEntity?

    @Query("SELECT sortOrder FROM admin_users WHERE id = :id LIMIT 1")
    fun findUserSortOrder(id: String): Long?

    @Query("SELECT MIN(sortOrder) FROM admin_users")
    fun minUserSortOrder(): Long?

    @Upsert
    fun upsertUser(item: AdminUserEntity)

    @Upsert
    fun upsertUsers(items: List<AdminUserEntity>)

    @Query("DELETE FROM admin_users WHERE id = :id")
    fun deleteUser(id: String)

    @Query("DELETE FROM admin_users")
    fun clearUsers()

    @Query("SELECT COUNT(*) FROM admin_users WHERE status = :status")
    fun countUsersByStatus(status: String): Int

    @Query("SELECT * FROM admin_reviews ORDER BY sortOrder ASC")
    fun getReviews(): List<AdminReviewEntity>

    @Query("SELECT * FROM admin_reviews WHERE id = :id LIMIT 1")
    fun findReview(id: String): AdminReviewEntity?

    @Upsert
    fun upsertReview(item: AdminReviewEntity)

    @Upsert
    fun upsertReviews(items: List<AdminReviewEntity>)

    @Query("UPDATE admin_reviews SET status = :status, reportReason = :reportReason WHERE id = :id")
    fun updateReviewStatus(id: String, status: String, reportReason: String?)

    @Query("UPDATE admin_reviews SET status = :status WHERE id = :id")
    fun setReviewStatus(id: String, status: String)

    @Query("DELETE FROM admin_reviews WHERE id = :id")
    fun deleteReview(id: String)

    @Query("DELETE FROM admin_reviews")
    fun clearReviews()

    @Query("SELECT COUNT(*) FROM admin_reviews WHERE status = :status")
    fun countReviewsByStatus(status: String): Int

    @Transaction
    fun replaceAllSeedData(
        destinations: List<AdminDestinationEntity>,
        categories: List<AdminCategoryEntity>,
        users: List<AdminUserEntity>,
        reviews: List<AdminReviewEntity>,
        marker: AdminSeedMarkerEntity
    ) {
        clearDestinations()
        clearCategories()
        clearUsers()
        clearReviews()
        clearSeedMarker()
        if (destinations.isNotEmpty()) upsertDestinations(destinations)
        if (categories.isNotEmpty()) upsertCategories(categories)
        if (users.isNotEmpty()) upsertUsers(users)
        if (reviews.isNotEmpty()) upsertReviews(reviews)
        upsertSeedMarker(marker)
    }
}
