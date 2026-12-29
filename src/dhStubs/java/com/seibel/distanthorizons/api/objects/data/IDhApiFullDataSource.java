package com.seibel.distanthorizons.api.objects.data;

import java.util.List;

public interface IDhApiFullDataSource {
    int getWidthInDataColumns();
    default List<DhApiTerrainDataPoint> setApiDataPointColumn(int relX, int relZ, List<DhApiTerrainDataPoint> dataPoints) { return null; }
}
