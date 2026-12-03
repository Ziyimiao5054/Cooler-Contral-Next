# Keep the semantic protocol API intact: vendor implementations are reached by class name
# from the factory, and the UI reads nothing but the public model types.
-keep class dev.cooler.control.protocol.** { *; }
-keep class dev.cooler.control.vendor.** { *; }
