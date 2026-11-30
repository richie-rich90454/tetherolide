# Performance

The syntax policy restricts language features, not algorithms. Indexed lookups, hash-based deduplication, bounded queues, incremental parsing, and streaming storage are used throughout; blocking I/O has been moved off the JavaFX application thread and stream buffers and queues are bounded. Measurements and complexity notes are in `PERFORMANCE_RESULTS.md` and `ALGORITHM_COMPLEXITY.md`. Memory-budget targets remain provisional: the opt-in budget probe is in progress and no threshold claim is made.
