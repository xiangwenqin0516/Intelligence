package com.xwq.intelligence.fuel;

/**
 * 燃料类型。
 * <ul>
 *   <li>GASOLINE_92 / 95 / 98：汽油（标号）</li>
 *   <li>DIESEL：柴油</li>
 *   <li>ELECTRIC：电（{@code volumeL} 字段填 kWh）</li>
 *   <li>HYBRID：混动（按油算，electric 单独计）</li>
 * </ul>
 */
public enum FuelType {
    GASOLINE_92,
    GASOLINE_95,
    GASOLINE_98,
    DIESEL,
    ELECTRIC,
    HYBRID
}
