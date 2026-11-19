# Unified decision engine and timeout budget

Bop will execute on-device decision model inference through a unified `DecisionEngine` component running on `Dispatchers.Default` with a strict 80-millisecond timeout deadline. If inference exceeds the deadline or fails, the keyboard falls back immediately to deterministic regex and literal text insertion to guarantee a responsive typing experience. Users can toggle smart voice commands in Settings, where the feature is enabled by default on compatible mid-range and flagship model tiers.
