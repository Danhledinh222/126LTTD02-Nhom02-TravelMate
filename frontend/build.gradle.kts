// Cấu hình dựng dùng chung cho các mô-đun của dự án.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.google.services) apply false
}