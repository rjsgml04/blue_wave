plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "mobile.example.bluewave"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "mobile.example.bluewave"
        minSdk = 24
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    testOptions {
        // JVM 단위 테스트에서 Color 같은 안드로이드 클래스를 호출해도 죽지 않고 기본값을 돌려준다.
        unitTests.isReturnDefaultValues = true
    }
    // 이미지와 소리를 종류별 폴더에 나눠 두기 위한 설정.
    // 안드로이드는 res 안에 하위 폴더를 허용하지 않아서, 폴더마다 res 폴더 하나로 등록한다.
    // (각 폴더 안의 drawable-nodpi / raw 구조는 그대로여야 한다.)
    sourceSets {
        getByName("main") {
            res.directories.addAll(
                listOf(
                    "src/main/images/background",  // 배경 (background_)
                    "src/main/images/interface",   // 버튼, 팝업 등 (interface_)
                    "src/main/images/character",   // 아군 캐릭터 (character_)
                    "src/main/images/enemy",       // 적 (enemy_)
                    "src/main/images/effect",      // 이펙트 (effect_)
                    "src/main/sounds/background_music"  // 배경음악 (background_music_)
                )
            )
        }
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}