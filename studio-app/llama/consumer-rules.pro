# Called from native code by name (JNI); R8 must not rename or remove them.
-keep class app.kiln.llama.LlamaNative { native <methods>; *; }
-keep interface app.kiln.llama.TokenSink { *; }
-keep class * implements app.kiln.llama.TokenSink { boolean onBytes(byte[]); }
