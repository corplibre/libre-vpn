# Engines are found by ServiceLoader; native methods are looked up by name.
-keep class info.rex.libre.vpn.wireguard.WireGuardEngine { <init>(); }
-keep class info.rex.libre.vpn.wireguard.WgGo { *; }
-keepnames class info.rex.libre.vpn.core.Engine
