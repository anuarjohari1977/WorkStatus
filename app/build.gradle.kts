import java.security.KeyStore
import java.util.Properties

plugins {
    id("com.android.application")
}

// Kunci tandatangan tetap: semua versi akan datang mesti guna kunci yang sama supaya boleh "update" tanpa uninstall.
// Kata laluan dibaca dari keystore/keystore.properties (komputer sendiri) atau env KS_PASS (GitHub Secret).
val ksProps = Properties().apply {
    val f = rootProject.file("keystore/keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val ksFile = rootProject.file(ksProps.getProperty("storeFile", "keystore/statuskerja.jks"))
val ksPass: String = (ksProps.getProperty("storePassword") ?: System.getenv("KS_PASS") ?: "").trim()
val hasReleaseKey = ksFile.exists() && ksPass.isNotEmpty() && runCatching {
    val ks = KeyStore.getInstance("PKCS12")
    ksFile.inputStream().use { input -> ks.load(input, ksPass.toCharArray()) }
}.isSuccess
if (!hasReleaseKey) {
    logger.warn("⚠ Kunci StatusKerja tiada atau kata laluan KS_PASS kosong/salah — APK ditandatangan dengan kunci debug sementara. Tambah GitHub Secret KS_PASS.")
}

android {
    namespace = "my.fhs.workstatus"
    compileSdk = 35

    defaultConfig {
        applicationId = "my.fhs.workstatus"
        minSdk = 26
        targetSdk = 34
        versionCode = 100
        versionName = "4.0"
    }

    signingConfigs {
        if (hasReleaseKey) {
            create("release") {
                storeFile = ksFile
                storePassword = ksPass
                keyAlias = ksProps.getProperty("keyAlias", "statuskerja")
                keyPassword = (ksProps.getProperty("keyPassword") ?: ksPass).trim()
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = if (hasReleaseKey) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
        }
        debug {
            if (hasReleaseKey) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

}
