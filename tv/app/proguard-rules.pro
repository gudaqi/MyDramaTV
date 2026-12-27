# 保留 gomobile 生成的 JNI 桥接类，防止后续开启混淆时被裁剪
-keep class com.mydramatv.core.** { *; }
-keep class go.** { *; }
