-keep class com.bendanxiaogou.hfut.** { *; }
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keepattributes JavascriptInterface,Signature,InnerClasses,EnclosingMethod
-dontwarn androidx.**
