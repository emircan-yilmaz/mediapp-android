plugins {
    alias(libs.plugins.android.application) apply false
    // Not applied to modules (AGP 9 compiles Kotlin itself); only pins the Kotlin version.
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.room) apply false
}
