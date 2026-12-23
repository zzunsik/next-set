import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room3)
    alias(libs.plugins.roborazzi)
}

// 앱 버전은 여기 한 곳에서 정한다. 릴리스 태그는 `v<versionName>`이고 릴리스 워크플로가 둘이 같은지 본다.
// versionName은 MAJOR.MINOR.PATCH, 시험판은 MAJOR.MINOR.PATCH-rc.N이다.
// versionCode는 versionName에서 계산한다: major * 10_000 + minor * 100 + patch(예: 0.1.0 → 100, 0.2.1 → 201).
// 그래서 minor와 patch는 0~99만 쓴다. 시험판(-rc.N)은 정식판과 같은 versionCode를 쓴다.
// 같은 계산이 scripts/release-version.mjs에 있고, CI가 릴리스 APK를 그 스크립트로 확인한다. 자세한 규칙은 AGENTS.md "릴리스".
val appVersionName = "0.2.0-rc.1"
val appVersionCode = run {
    val match = Regex("""(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)(-rc\.[1-9][0-9]*)?""").matchEntire(appVersionName)
        ?: throw GradleException("versionName은 MAJOR.MINOR.PATCH 또는 MAJOR.MINOR.PATCH-rc.N 꼴이어야 합니다: $appVersionName")
    val (major, minor, patch) = match.groupValues.subList(1, 4).map { it.toLong() }
    if (minor > 99 || patch > 99) throw GradleException("MINOR와 PATCH는 0~99만 씁니다: $appVersionName")
    val code = major * 10_000 + minor * 100 + patch
    if (code > 2_100_000_000) throw GradleException("versionCode가 Android 최댓값을 넘습니다: $appVersionName")
    code.toInt()
}

// 릴리스 서명 정보는 저장소에 두지 않는다(NF-11). 환경 변수나 Gradle 속성(-P, ~/.gradle/gradle.properties)으로만 받는다.
// 키스토어 경로가 없으면 서명 설정을 만들지 않는다. 그때 assembleRelease는 서명하지 않은 APK를 만들고
// 디버그 빌드와 CI 검사는 그대로 돈다. PKCS12 키스토어는 키 비밀번호가 키스토어 비밀번호와 같아서
// 키 비밀번호를 따로 주지 않으면 키스토어 비밀번호를 쓴다.
fun releaseSigningValue(name: String): String? =
    providers.environmentVariable(name).orElse(providers.gradleProperty(name)).orNull?.takeIf { it.isNotEmpty() }

val releaseStoreFile = releaseSigningValue("NEXTSET_RELEASE_STORE_FILE")
val releaseStorePassword = releaseSigningValue("NEXTSET_RELEASE_STORE_PASSWORD")
val releaseKeyAlias = releaseSigningValue("NEXTSET_RELEASE_KEY_ALIAS")
val releaseKeyPassword = releaseSigningValue("NEXTSET_RELEASE_KEY_PASSWORD") ?: releaseStorePassword

android {
    namespace = "io.github.zzunsik.nextset"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "io.github.zzunsik.nextset"
        minSdk = 26
        targetSdk = 37
        versionCode = appVersionCode
        versionName = appVersionName
    }

    signingConfigs {
        if (releaseStoreFile != null) {
            if (releaseStorePassword == null || releaseKeyAlias == null) {
                throw GradleException(
                    "NEXTSET_RELEASE_STORE_FILE이 있으면 NEXTSET_RELEASE_STORE_PASSWORD와 NEXTSET_RELEASE_KEY_ALIAS도 있어야 합니다.",
                )
            }
            create("release") {
                storeFile = file(releaseStoreFile)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            // 디버그 빌드는 패키지 이름이 io.github.zzunsik.nextset.debug라서 서명한 릴리스 앱 옆에 따로 설치되고
            // 기록(데이터베이스)도 따로 쓴다(#176). 앱 이름은 src/debug/res/values/strings.xml이 "다음 세트 (디버그)"로 바꾼다.
            // 코드 패키지(namespace, Kotlin 패키지)는 그대로다.
            applicationIdSuffix = ".debug"
        }
        release {
            // 코드와 리소스를 줄인다(R8). 근거와 확인한 흐름은 docs/architecture.md "코드 축소(R8)".
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_25
        targetCompatibility = JavaVersion.VERSION_25
    }

    testOptions {
        unitTests {
            // Robolectric이 앱 리소스(문구, 테마)를 읽을 수 있게 한다.
            isIncludeAndroidResources = true
        }
    }

    buildFeatures {
        compose = true
    }

    sourceSets {
        // MigrationTestHelper는 스키마 JSON을 앱의 assets에서 읽는다. 단위 테스트는 디버그 빌드의 병합된
        // assets를 읽으므로 디버그 소스 세트에만 스키마 폴더를 더한다. 릴리스 APK에는 들어가지 않는다
        // (docs/architecture.md "마이그레이션 테스트").
        getByName("debug").assets.directories.add("$projectDir/schemas")
    }
}

room3 {
    // 스키마 JSON을 내보내 커밋한다(docs/architecture.md "스키마 버전 관리").
    schemaDirectory("$projectDir/schemas")
}

roborazzi {
    // 기준 이미지는 저장소에 커밋한다. build/ 아래는 .gitignore 대상이라 따로 둔다.
    outputDir.set(file("src/test/screenshots"))
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_25)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    debugImplementation(libs.androidx.compose.ui.tooling)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.room3.runtime)
    implementation(libs.androidx.sqlite.bundled)
    ksp(libs.androidx.room3.compiler)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.reorderable)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    // JVM 테스트에서 BundledSQLiteDriver의 네이티브 라이브러리를 올린다.
    testImplementation(libs.androidx.sqlite.bundled.jvm)
    testImplementation(libs.androidx.room3.testing)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.accessibility.check)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
