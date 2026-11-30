-keepclasseswithmembernames class at.bernhardberger.tvhplayer.video.ffmpeg.FfmpegVideoDecoder {
    native <methods>;
}

# JNI ThrowNew uses this constructor on the class passed from Java.
-keepclassmembers,allowobfuscation class androidx.media3.decoder.DecoderException {
    <init>(java.lang.String);
}
