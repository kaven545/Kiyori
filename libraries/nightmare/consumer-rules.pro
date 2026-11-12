# 原版 JNI 通过稳定名称查找类和回调；不能由 R8 改名。
-keep class com.abrah.nightmare.JsRuntime { *; }
-keep class com.abrah.nightmare.JsRuntime$* { *; }
-keep class com.abrah.nightmare.JsException { *; }
-keep class com.abrah.nightmare.npu.QnnRunner { *; }
-keep class com.abrah.nightmare.npu.QnnRunner$* { *; }
-keep class com.abrah.nightmare.npu.** { native <methods>; }
-keep class io.github.yinvoker.foxlet.NativeBridge { *; }
-keepclasseswithmembernames,includedescriptorclasses class * { native <methods>; }
