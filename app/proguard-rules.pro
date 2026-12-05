# Pertahankan seluruh metode JavascriptInterface agar bridge ujian tidak terhapus jika R8 diaktifkan
-keepattributes JavascriptInterface
-keepattributes *Annotation*
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class id.sch.smkn1gondang.portalbelajar.MainActivity$ExamBridge { *; }
