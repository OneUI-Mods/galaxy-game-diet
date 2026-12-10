# ==============================================================================
# Galaxy Game Diet R8 最適化ルール
# ==============================================================================

# 積極的なインライン化・アクセス最適化・内部パッケージ集約を有効化
-optimizationpasses 5
-allowaccessmodification
-repackageclasses 'o'

# Material 3 / AndroidX コンポーネント用の基本属性保持
-keepattributes *Annotation*,Signature
