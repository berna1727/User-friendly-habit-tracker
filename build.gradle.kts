plugins {
    id("com.android.application") version "8.13.2" apply false
    id("org.jetbrains.kotlin.android") version "2.2.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.21" apply false
}

// Windows'ta test süreci, yolunda ASCII dışı karakter olan sınıfları bulamıyor (proje_kodları).
// Yalnızca böyle bir yolda derleme çıktısı kullanıcı klasöründeki .ajanda-build altına yazılır.
if (rootDir.path.any { it.code > 127 }) {
    allprojects {
        layout.buildDirectory.set(File(System.getProperty("user.home"), ".ajanda-build/$name"))
    }
}
