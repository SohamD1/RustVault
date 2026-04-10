package com.rustvault.api.cluster;

public record NodeHealth(boolean healthy, long sstableCount, long memtableEntries) {}

