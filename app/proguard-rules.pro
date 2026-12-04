# JAudioTagger instantiates tag and frame classes by reflection and references desktop AWT/ImageIO
# classes conditionally outside Android mode.
-keep class org.jaudiotagger.** { *; }
-dontwarn java.awt.**
-dontwarn javax.imageio.**
-dontwarn java.beans.**
-dontwarn org.jaudiotagger.**
