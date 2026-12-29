package com.seibel.distanthorizons.api.objects;

public class DhApiResult<T> {
    public final boolean success;
    public final T payload;

    private DhApiResult() { success = false; payload = null; }
}
