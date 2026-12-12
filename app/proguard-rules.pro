# R8/ProGuard rules for Valence.
# Keep the NAMES of Valence's own classes (they are still shrunk and optimised): tools/privacy_check.py reads the finished
# APK's dex to prove which classes touch what, and needs the real names.
-keepnames class io.github.namanwtf.valence.**
-keepnames class io.github.namanwtf.cosmos.**
