# Release androidTest APK 同样经 R8 混淆。若其重命名类留在默认包（短类名如 w / o1），
# 会在 instrumentation 进程里经父加载器优先策略遮蔽 Mihon 扩展 APK 自身的默认包短类名，
# 导致扩展类 VerifyError。这里与宿主 release 一致，把重命名类收拢到独立包。
-repackageclasses 'com.sasa.box.r8test'
