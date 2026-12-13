package com.xwq.intelligence.ledger;

import java.util.List;

/**
 * 类别扩展字段 schema。
 * <p><b>ledger 包内自带</b>，不引用 {@code expense} 包的任何类——保持模块完全隔离。
 * 格式与项目里已有的扩展字段机制一致（前端按 fields 动态渲染表单）。</p>
 *
 * <p>序列化到 {@link LedgerCategory#getMetaSchema()}：</p>
 * <pre>
 * {
 *   "fields": [
 *     {"key":"quantity","label":"数量","type":"number","required":false},
 *     {"key":"isNecessary","label":"是否必需品","type":"boolean","required":false}
 *   ]
 * }
 * </pre>
 */
public final class LedgerMetaSchema {

    private LedgerMetaSchema() {}

    public record Field(
        String key,         // 字段名（与 metaJson 中的 key 对应）
        String label,       // 显示名
        String type,        // 类型: number / string / boolean / date / select / text
        boolean required,   // 是否必填
        String unit,        // 单位（可选）
        List<String> options // select 类型的选项（可选）
    ) {}

    public record Schema(List<Field> fields) {}

    /** 空 schema：大多数日常类别不需要扩展字段 */
    public static final String EMPTY = """
        {"fields":[]}
""".strip();

    public static final String SHOPPING = """
        {
          "fields": [
            {"key":"quantity","label":"数量","type":"number","required":false},
            {"key":"isNecessary","label":"是否必需品","type":"boolean","required":false}
          ]
        }
""".strip();

    public static final String SOCIAL = """
        {
          "fields": [
            {"key":"event","label":"场合","type":"select","required":false,
             "options":["吃饭","喝茶","礼物","娱乐","帮忙","其他"]},
            {"key":"personCount","label":"人数","type":"number","required":false,"unit":"人"}
          ]
        }
""".strip();

    public static final String TRAVEL = """
        {
          "fields": [
            {"key":"destination","label":"目的地","type":"string","required":false},
            {"key":"days","label":"天数","type":"number","required":false,"unit":"天"},
            {"key":"transport","label":"交通方式","type":"select","required":false,
             "options":["飞机","高铁","自驾","大巴","轮船","其他"]}
          ]
        }
""".strip();

    public static final String EDUCATION = """
        {
          "fields": [
            {"key":"course","label":"课程/书籍","type":"string","required":false}
          ]
        }
""".strip();
}
