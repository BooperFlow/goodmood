# OkHttp поставляет свои правила; org.json — часть Android.
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Виджеты Glance находятся по имени класса. R8 сливал похожие классы виджетов
# (TodayWidget → QuickMoodWidget), и все виджеты рисовали одно и то же.
-keep class dev.goodmood.widget.** { *; }
-keep class * extends androidx.glance.appwidget.GlanceAppWidget { *; }
-keep class * extends androidx.glance.appwidget.GlanceAppWidgetReceiver { *; }
-keep class * implements androidx.glance.appwidget.action.ActionCallback { *; }
