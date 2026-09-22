package com.example.foodrecommend.agent.bi.fc;

import com.example.foodrecommend.agent.bi.fc.DishImportParser.ErrorRow;
import com.example.foodrecommend.agent.bi.fc.DishImportParser.ParseResult;
import com.example.foodrecommend.agent.bi.fc.DishImportParser.ParsedRow;
import com.example.foodrecommend.entity.Dish;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatNoException;

/**
 * {@link DishImportParser} 单元测试：用 POI 在内存中即时生成 xlsx 字节，
 * 覆盖表头校验、逐行规则、重名去重、截断与损坏文件降级。
 */
class DishImportParserTest {

    private static final String[] HEADERS = {"菜品名称", "价格"};

    // ---------------- 测试数据构造 ----------------

    /** 生成 xlsx 字节；cells 中为 null 的列不创建单元格。 */
    private static byte[] xlsx(String[] headers, List<String[]> rows) throws IOException {
        try (XSSFWorkbook workbook = new XSSFWorkbook();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet("菜品");
            Row headerRow = sheet.createRow(0);
            for (int c = 0; c < headers.length; c++) {
                headerRow.createCell(c).setCellValue(headers[c]);
            }
            for (int r = 0; r < rows.size(); r++) {
                Row row = sheet.createRow(r + 1);
                String[] cells = rows.get(r);
                for (int c = 0; c < cells.length; c++) {
                    if (cells[c] != null) {
                        row.createCell(c).setCellValue(cells[c]);
                    }
                }
            }
            workbook.write(out);
            return out.toByteArray();
        }
    }

    private static ParseResult parse(byte[] bytes, Set<String> existing) {
        return DishImportParser.parse(new ByteArrayInputStream(bytes), existing);
    }

    private static ParseResult parse(byte[] bytes) {
        return parse(bytes, Set.of());
    }

    private static List<String> reasons(ParseResult result) {
        List<String> list = new ArrayList<>();
        for (ErrorRow row : result.errorRows) {
            list.add(row.reason);
        }
        return list;
    }

    private static List<String> names(ParseResult result) {
        List<String> list = new ArrayList<>();
        for (ParsedRow row : result.validRows) {
            list.add(row.dish.getName());
        }
        return list;
    }

    // ---------------- 用例 ----------------

    @Test
    @DisplayName("全部合法行：全部进入 validRows，errorRows 为空")
    void allValidRows() throws IOException {
        byte[] bytes = xlsx(HEADERS, List.<String[]>of(new String[]{"宫保鸡丁", "38"},
                new String[]{"水煮鱼", "58.5"}));

        ParseResult result = parse(bytes);

        assertThat(result.headerErrors).isEmpty();
        assertThat(result.errorRows).isEmpty();
        assertThat(result.truncated).isFalse();
        assertThat(result.totalRows).isEqualTo(2);
        assertThat(names(result)).containsExactly("宫保鸡丁", "水煮鱼");
        assertThat(result.validRows.get(0).rowNum).isEqualTo(2);
        assertThat(result.validRows.get(0).dish.getPrice()).isEqualByComparingTo("38");
        assertThat(result.validRows.get(1).dish.getPrice()).isEqualByComparingTo("58.5");
        assertThat(result.validRows.get(0).dish.getStatus()).isEqualTo(1);
    }

    @Test
    @DisplayName("可选列完整映射：文本/数值/库存/状态正确落到 Dish 字段")
    void optionalColumnsMapped() throws IOException {
        String[] headers = {"菜品名称", "价格", "分类", "口味", "适合人群", "场景", "标签",
                "配料", "图片URL", "描述", "热量", "蛋白质", "脂肪", "碳水", "库存", "状态"};
        byte[] bytes = xlsx(headers, List.<String[]>of(new String[]{"剁椒鱼头", "78", "湘菜", "辣", "成人", "午餐", "招牌,下饭",
                        "鱼头，剁椒 , 姜", "https://cdn/x.png", "经典湘菜", "520", "35.5",
                        "22", "12", "30", "0"}));

        ParseResult result = parse(bytes);

        assertThat(result.errorRows).isEmpty();
        assertThat(result.validRows).hasSize(1);
        Dish dish = result.validRows.get(0).dish;
        assertThat(dish.getName()).isEqualTo("剁椒鱼头");
        assertThat(dish.getCategory()).isEqualTo("湘菜");
        assertThat(dish.getTaste()).isEqualTo("辣");
        assertThat(dish.getSuitablePeople()).isEqualTo("成人");
        assertThat(dish.getScene()).isEqualTo("午餐");
        assertThat(dish.getTags()).isEqualTo("招牌,下饭");
        // 中文逗号归一化为英文逗号并去空白
        assertThat(dish.getIngredients()).isEqualTo("鱼头,剁椒,姜");
        assertThat(dish.getImageUrl()).isEqualTo("https://cdn/x.png");
        assertThat(dish.getDescription()).isEqualTo("经典湘菜");
        assertThat(dish.getCalories()).isEqualTo(520);
        assertThat(dish.getProtein()).isEqualByComparingTo("35.5");
        assertThat(dish.getFat()).isEqualByComparingTo("22");
        assertThat(dish.getCarbohydrate()).isEqualByComparingTo("12");
        assertThat(dish.getStock()).isEqualTo(30);
        assertThat(dish.getStatus()).isZero();
    }

    @Test
    @DisplayName("缺必需列「价格」：返回 headerErrors，不产出任何行")
    void missingRequiredColumn() throws IOException {
        byte[] bytes = xlsx(new String[]{"菜品名称", "分类"}, List.<String[]>of(new String[]{"宫保鸡丁", "川菜"}));

        ParseResult result = parse(bytes);

        assertThat(result.headerErrors).isNotEmpty();
        assertThat(result.headerErrors).anyMatch(msg -> msg.contains("价格"));
        assertThat(result.validRows).isEmpty();
        assertThat(result.errorRows).isEmpty();
    }

    @Test
    @DisplayName("名称为空 / 超 60 字 / 与库中重名：各自产出对应错误原因")
    void nameRules() throws IOException {
        String longName = "名".repeat(61);
        byte[] bytes = xlsx(HEADERS, List.<String[]>of(new String[]{"", "10"},
                new String[]{longName, "10"},
                new String[]{"水煮鱼", "10"},
                new String[]{"正常菜", "10"}));

        ParseResult result = parse(bytes, Set.of("水煮鱼"));

        assertThat(reasons(result)).containsExactlyInAnyOrder(
                "菜品名称不能为空", "菜品名称过长(>60字)", "菜品名称已存在");
        assertThat(names(result)).containsExactly("正常菜");
        assertThat(result.errorRows).allMatch(row -> row.rowNum >= 2);
    }

    @Test
    @DisplayName("文件内重名：第二条报「文件内菜品名称重复」，保留第一条")
    void duplicateWithinFile() throws IOException {
        byte[] bytes = xlsx(HEADERS, List.<String[]>of(new String[]{"宫保鸡丁", "38"},
                new String[]{"水煮鱼", "58"},
                new String[]{"宫保鸡丁", "39"}));

        ParseResult result = parse(bytes);

        assertThat(names(result)).containsExactly("宫保鸡丁", "水煮鱼");
        assertThat(reasons(result)).containsExactly("文件内菜品名称重复");
        assertThat(result.errorRows.get(0).rowNum).isEqualTo(4);
        assertThat(result.errorRows.get(0).rawName).isEqualTo("宫保鸡丁");
    }

    @Test
    @DisplayName("价格为空 / 非数字 / 负数 / 超上限：四种都报价格非法")
    void priceRules() throws IOException {
        byte[] bytes = xlsx(HEADERS, List.<String[]>of(new String[]{"菜A", null},
                new String[]{"菜B", "abc"},
                new String[]{"菜C", "-1"},
                new String[]{"菜D", "999999"}));

        ParseResult result = parse(bytes);

        assertThat(result.validRows).isEmpty();
        assertThat(reasons(result)).containsExactly(
                "价格非法（需为 0-99999 的数字）",
                "价格非法（需为 0-99999 的数字）",
                "价格非法（需为 0-99999 的数字）",
                "价格非法（需为 0-99999 的数字）");
    }

    @Test
    @DisplayName("可选数值列（热量）非法：该行报错，其它行不受影响")
    void optionalNumericColumnInvalid() throws IOException {
        byte[] bytes = xlsx(new String[]{"菜品名称", "价格", "热量"}, List.<String[]>of(new String[]{"坏热量菜", "20", "abc"},
                new String[]{"好菜", "30", "220"}));

        ParseResult result = parse(bytes);

        assertThat(reasons(result)).containsExactly("热量非法");
        assertThat(result.errorRows.get(0).rawName).isEqualTo("坏热量菜");
        assertThat(names(result)).containsExactly("好菜");
        assertThat(result.validRows.get(0).dish.getCalories()).isEqualTo(220);
    }

    @Test
    @DisplayName("可选数值列非法也不污染同行的其它字段校验（蛋白质/脂肪/碳水/库存）")
    void otherNumericColumnsInvalid() throws IOException {
        String[] headers = {"菜品名称", "价格", "蛋白质", "脂肪", "碳水", "库存"};
        byte[] bytes = xlsx(headers, List.<String[]>of(new String[]{"菜E", "10", "x", "y", "z", "w"}));

        ParseResult result = parse(bytes);

        assertThat(reasons(result)).containsExactlyInAnyOrder(
                "蛋白质非法", "脂肪非法", "碳水非法", "库存非法");
    }

    @Test
    @DisplayName("状态既非 0 也非 1：报状态非法")
    void statusInvalid() throws IOException {
        byte[] bytes = xlsx(new String[]{"菜品名称", "价格", "状态"}, List.<String[]>of(new String[]{"菜F", "10", "7"}));

        ParseResult result = parse(bytes);

        assertThat(reasons(result)).containsExactly("状态非法（需为 0 或 1）");
        assertThat(result.validRows).isEmpty();
    }

    @Test
    @DisplayName("空行被跳过：不计入错误，也不计入 totalRows")
    void blankRowsSkipped() throws IOException {
        byte[] bytes = xlsx(HEADERS, Arrays.asList(
                new String[]{"宫保鸡丁", "38"},
                new String[]{null, null},
                new String[]{null, null},
                new String[]{"水煮鱼", "58"}));

        ParseResult result = parse(bytes);

        assertThat(result.errorRows).isEmpty();
        assertThat(result.validRows).hasSize(2);
        assertThat(result.totalRows).isEqualTo(2);
    }

    @Test
    @DisplayName("超过 500 行：截断为前 500 行并标记 truncated=true")
    void truncateOverMaxRows() throws IOException {
        List<String[]> rows = new ArrayList<>();
        for (int i = 0; i < 501; i++) {
            rows.add(new String[]{"批量菜" + i, "10"});
        }
        byte[] bytes = xlsx(HEADERS, rows);

        ParseResult result = parse(bytes);

        assertThat(result.truncated).isTrue();
        assertThat(result.validRows).hasSize(DishImportParser.MAX_ROWS);
        assertThat(result.validRows.size()).isLessThanOrEqualTo(500);
        assertThat(result.errorRows).isEmpty();
        assertThat(result.totalRows).isEqualTo(DishImportParser.MAX_ROWS);
        assertThat(result.validRows.get(result.validRows.size() - 1).dish.getName())
                .isEqualTo("批量菜" + (DishImportParser.MAX_ROWS - 1));
    }

    @Test
    @DisplayName("损坏字节（非 xlsx）：转为 headerErrors，且不抛异常")
    void corruptedBytes() {
        byte[] bytes = "this is definitely not an xlsx file".getBytes(StandardCharsets.UTF_8);

        assertThatCode(() -> {
            ParseResult result = parse(bytes);
            assertThat(result.headerErrors).isNotEmpty();
            assertThat(result.headerErrors).anyMatch(msg -> msg.contains("文件无法解析"));
            assertThat(result.validRows).isEmpty();
            assertThat(result.errorRows).isEmpty();
        }).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("空输入流：转为文件级错误，且不抛异常")
    void emptyStream() {
        assertThatNoException().isThrownBy(() -> {
            ParseResult result = DishImportParser.parse(
                    new ByteArrayInputStream(new byte[0]), Set.of());
            assertThat(result.headerErrors).isNotEmpty();
            assertThat(result.validRows).isEmpty();
        });
    }

    @Test
    @DisplayName("列乱序 + 表头含首尾空格：仍能按名称正确解析")
    void shuffledHeadersWithSpaces() throws IOException {
        String[] headers = {"  价格 ", "分类", "  菜品名称"};
        byte[] bytes = xlsx(headers, List.<String[]>of(new String[]{"12.5", "热菜", "宫保鸡丁"}));

        ParseResult result = parse(bytes);

        assertThat(result.headerErrors).isEmpty();
        assertThat(result.errorRows).isEmpty();
        assertThat(result.validRows).hasSize(1);
        Dish dish = result.validRows.get(0).dish;
        assertThat(dish.getName()).isEqualTo("宫保鸡丁");
        assertThat(dish.getCategory()).isEqualTo("热菜");
        assertThat(dish.getPrice()).isEqualByComparingTo(new BigDecimal("12.5"));
    }

    @Test
    @DisplayName("existingNames 为 null：按空库处理，不抛异常")
    void nullExistingNames() throws IOException {
        byte[] bytes = xlsx(HEADERS, List.<String[]>of(new String[]{"宫保鸡丁", "38"}));

        ParseResult result = DishImportParser.parse(new ByteArrayInputStream(bytes), null);

        assertThat(result.headerErrors).isEmpty();
        assertThat(result.validRows).hasSize(1);
    }

    @Test
    @DisplayName("表头之外没有数据行：结果为空但无错误")
    void headerOnly() throws IOException {
        byte[] bytes = xlsx(HEADERS, List.of());

        ParseResult result = parse(bytes);

        assertThat(result.headerErrors).isEmpty();
        assertThat(result.validRows).isEmpty();
        assertThat(result.errorRows).isEmpty();
        assertThat(result.totalRows).isZero();
        assertThat(result.truncated).isFalse();
    }

    @Test
    @DisplayName("测试内构造的 xlsx 可被重新读回（辅助方法自检）")
    void builderSanityCheck() throws IOException {
        byte[] bytes = xlsx(HEADERS, List.<String[]>of(new String[]{"自检菜", "1"}));
        ParseResult result = parse(bytes, new HashSet<>());
        assertThat(result.validRows).hasSize(1);
    }
}
