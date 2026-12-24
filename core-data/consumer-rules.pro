# kotlinx.serialization：保留生成的序列化器
-keepattributes *Annotation*, InnerClasses
-keepclassmembers class com.yijie.xiangqi.data.** {
    *** Companion;
}
-keepclasseswithmembers class com.yijie.xiangqi.data.** {
    kotlinx.serialization.KSerializer serializer(...);
}
# Room 实体与 DAO 由 KSP 生成，保留实现类
-keep class * extends androidx.room.RoomDatabase
-dontwarn okhttp3.internal.platform.**
