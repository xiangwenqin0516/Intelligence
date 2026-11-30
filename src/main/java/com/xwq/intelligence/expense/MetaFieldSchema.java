package com.xwq.intelligence.expense;

import java.util.List;

/**
 * 类别扩展字段 schema。
 * <p>用于描述一个费用类别有哪些"特有字段"（除公共字段：金额/日期/里程/描述/备注）。</p>
 *
 * <p>序列化为 JSON 存在 {@link ExpenseCategory#getMetaSchema()}：</p>
 * <pre>
 * {
 *   "fields": [
 *     {"key":"volumeL","label":"加油量 (L)","type":"number","required":true,"unit":"L"},
 *     {"key":"pricePerL","label":"单价 (元/L)","type":"number","unit":"元/L"},
 *     {"key":"isFull","label":"是否加满","type":"boolean"},
 *     {"key":"station","label":"加油站","type":"string"}
 *   ]
 * }
 * </pre>
 */
public final class MetaFieldSchema {

    private MetaFieldSchema() {}

    public record Field(
        String key,         // 字段名（与 metaJson 中的 key 对应）
        String label,       // 显示名
        String type,        // 类型: number / string / boolean / date / select / text
        boolean required,   // 是否必填
        String unit,        // 单位（可选）
        List<String> options // select 类型的选项（可选）
    ) {}

    public record Schema(List<Field> fields) {}

    // ============== 系统预置类别的 schema ==============

    public static final String FUEL = """
        {
          "fields": [
            {"key":"volumeL","label":"加油量","type":"number","required":true,"unit":"L"},
            {"key":"pricePerL","label":"单价","type":"number","required":true,"unit":"元/L"},
            {"key":"isFull","label":"是否加满","type":"boolean","required":false},
            {"key":"station","label":"加油站","type":"string","required":false}
          ]
        }
        """;

    public static final String INSURANCE = """
        {
          "fields": [
            {"key":"company","label":"保险公司","type":"string","required":true},
            {"key":"policyNo","label":"保单号","type":"string","required":false},
            {"key":"type","label":"险种","type":"select","required":false,
             "options":["交强险","商业险(全险)","车损险","三者险","座位险","玻璃险","划痕险","自燃险","不计免赔"]},
            {"key":"startDate","label":"生效日期","type":"date","required":false},
            {"key":"endDate","label":"到期日期","type":"date","required":false}
          ]
        }
        """;

    public static final String MAINTENANCE = """
        {
          "fields": [
            {"key":"serviceType","label":"服务类型","type":"select","required":true,
             "options":["常规保养","小修","大修","事故维修","钣金喷漆","美容打蜡","贴膜","改装","其他"]},
            {"key":"shop","label":"服务门店","type":"string","required":false},
            {"key":"partsReplaced","label":"更换配件","type":"text","required":false},
            {"key":"nextServiceMileage","label":"下次保养里程","type":"number","required":false,"unit":"km"}
          ]
        }
        """;

    public static final String PARKING = """
        {
          "fields": [
            {"key":"location","label":"地点","type":"string","required":false},
            {"key":"duration","label":"时长","type":"string","required":false}
          ]
        }
        """;

    public static final String TOLL = """
        {
          "fields": [
            {"key":"fromLocation","label":"起点","type":"string","required":false},
            {"key":"toLocation","label":"终点","type":"string","required":false},
            {"key":"highway","label":"高速/路段","type":"string","required":false}
          ]
        }
        """;

    public static final String OTHER = """
        {"fields":[]}
        """;
}
