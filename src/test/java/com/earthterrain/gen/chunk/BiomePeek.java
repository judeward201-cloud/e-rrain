package com.earthterrain.gen.chunk;
import com.earthterrain.gen.core.BiomeId;
public final class BiomePeek { public static void main(String[] a) {
  ColumnSampler cs = new ColumnSampler(new RiverScan.Source(Long.parseLong(a[0]), null));
  int x0 = Integer.parseInt(a[1]), z0 = Integer.parseInt(a[2]);
  for (int j = -6; j <= 6; j++) { StringBuilder s = new StringBuilder();
    for (int i = -8; i <= 8; i++) { BiomeId b = cs.biomeAt(x0 + i * 16, z0 + j * 16); s.append(String.format("%-4s", b.name().replaceAll("([A-Z])[A-Z]*_?", "$1"))); }
    System.out.println(s); } } }
