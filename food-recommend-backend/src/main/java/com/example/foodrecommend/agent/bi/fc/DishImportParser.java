package com.example.foodrecommend.agent.bi.fc;

import com.example.foodrecommend.entity.Dish;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.InputStream;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Excel(.xlsx) 菜品批量导入解析器：纯「解析 + 校验」组件，不触碰数据库与业务编排。
 *
 * <p>约定：</p>
 * <ul>
 *   <li>取第一个 sheet，第 1 行为表头，从第 2 行开始为数据行；列顺序任意，按<b>表头名（首尾空白已忽略）</b>匹配。</li>
 *   <li>必需列：{@code 菜品名称}、{@code 价格}；其余列为可选，表里没有就当没填。</li>
 *   <li>逐行校验，错误行不阻断其它行，<b>收集全部错误</b>；同一行可能产出多条 {@link ErrorRow}（每条对应一条不通过的规则）。</li>
 *   <li>{@link #parse} 永不向上抛异常：文件损坏 / 非 xlsx / 空文件统一转为 {@link ParseResult#headerErrors}。</li>
 * </ul>
 *
 * <p>字段映射：{@code 菜品名称→name, 分类→category, 价格→price, 热量→calories, 蛋白质→protein,
 * 脂肪→fat, 碳水→carbohydrate, 口味→taste, 适合人群→suitablePeople, 场景→scene, 标签→tags,
 * 配料→ingredients, 图片URL→imageUrl, 描述→description, 库存→stock, 状态→status}。</p>
 */
@Slf4j
public class DishImportParser {

    /** 单次导入最多解析的数据行数（不含表头）；超出部分忽略并在结果里标记 {@code truncated=true}。 */
    public static final int MAX_ROWS = 500;

    /** 菜品名称最大长度。 */
    private static final int MAX_NAME_LENGTH = 60;

    private static final BigDecimal MIN_PRICE = BigDecimal.ZERO;
    private static final BigDecimal MAX_PRICE = new BigDecimal("99999");

    // ---------------- 表头列名 ----------------
    private static final String COL_NAME = "菜品名称";
    private static final String COL_PRICE = "价格";
    private static final String COL_CATEGORY = "分类";
    private static final String COL_TASTE = "口味";
    private static final String COL_SUITABLE_PEOPLE = "适合人群";
    private static final String COL_SCENE = "场景";
    private static final String COL_TAGS = "标签";
    private static final String COL_INGREDIENTS = "配料";
    private static final String COL_IMAGE_URL = "图片URL";
    private static final String COL_DESCRIPTION = "描述";
    private static final String COL_CALORIES = "热量";
    private static final String COL_PROTEIN = "蛋白质";
    private static final String COL_FAT = "脂肪";
    private static final String COL_CARBOHYDRATE = "碳水";
    private static final String COL_STOCK = "库存";
    private static final String COL_STATUS = "状态";

    // ---------------- 错误文案 ----------------
    private static final String ERR_NAME_EMPTY = "菜品名称不能为空";
    private static final String ERR_NAME_TOO_LONG = "菜品名称过长(>60字)";
    private static final String ERR_NAME_EXISTS = "菜品名称已存在";
    private static final String ERR_NAME_DUPLICATE_IN_FILE = "文件内菜品名称重复";
    private static final String ERR_PRICE = "价格非法（需为 0-99999 的数字）";
    private static final String ERR_CALORIES = "热量非法";
    private static final String ERR_PROTEIN = "蛋白质非法";
    private static final String ERR_FAT = "脂肪非法";
    private static final String ERR_CARBOHYDRATE = "碳水非法";
    private static final String ERR_STOCK = "库存非法";
    private static final String ERR_STATUS = "状态非法（需为 0 或 1）";

    private DishImportParser() {
    }

    /** 单条校验通过的数据行。 */
    public static class ParsedRow {
        /** Excel 中的 1-based 行号（表头为第 1 行）。 */
        public final int rowNum;
        /** 已映射的菜品实体（id / createTime / vectorStatus 等由后续入库环节填充）。 */
        public final Dish dish;

        public ParsedRow(int rowNum, Dish dish) {
            this.rowNum = rowNum;
            this.dish = dish;
        }

        public int getRowNum() {
            return rowNum;
        }

        public Dish getDish() {
            return dish;
        }
    }

    /** 单条校验不通过的数据行；同一行可能有多条。 */
    public static class ErrorRow {
        /** Excel 中的 1-based 行号（表头为第 1 行）。 */
        public final int rowNum;
        /** 中文错误原因，可直接透传给前端逐行提示。 */
        public final String reason;
        /** 该行读到的原始菜品名称，便于前端定位（可能为空）。 */
        public final String rawName;

        public ErrorRow(int rowNum, String reason, String rawName) {
            this.rowNum = rowNum;
            this.reason = reason;
            this.rawName = rawName;
        }

        public int getRowNum() {
            return rowNum;
        }

        public String getReason() {
            return reason;
        }

        public String getRawName() {
            return rawName;
        }
    }

    /** 解析结果。 */
    public static class ParseResult {
        /** 校验通过、可直接入库的行。 */
        public final List<ParsedRow> validRows = new ArrayList<>();
        /** 校验失败的行（按行号顺序、行内按规则顺序）。 */
        public final List<ErrorRow> errorRows = new ArrayList<>();
        /** 非空表示整个文件不可导入（缺必需列表头 / 文件损坏 / 空文件）。 */
        public final List<String> headerErrors = new ArrayList<>();
        /** 实际解析的数据行数（不含表头，不含被跳过的空行）。 */
        public int totalRows;
        /** 是否因超过 {@link #MAX_ROWS} 行而被截断。 */
        public boolean truncated;

        /** 是否存在文件级致命错误。 */
        public boolean hasHeaderErrors() {
            return !headerErrors.isEmpty();
        }
    }

    /**
     * 解析并校验 xlsx 菜品导入文件。
     *
     * @param in             xlsx 输入流（由调用方负责关闭）
     * @param existingNames  库中已有菜品名，用于查重；可为 {@code null}
     * @return 解析结果，永不为 {@code null}
     */
    public static ParseResult parse(InputStream in, Set<String> existingNames) {
        ParseResult result = new ParseResult();
        Set<String> names = existingNames == null ? Set.of() : existingNames;

        if (in == null) {
            result.headerErrors.add("文件为空");
            return result;
        }

        try (Workbook workbook = new XSSFWorkbook(in)) {
            if (workbook.getNumberOfSheets() == 0) {
                result.headerErrors.add("文件为空");
                return result;
            }

            Sheet sheet = workbook.getSheetAt(0);
            DataFormatter formatter = new DataFormatter();

            Row header = sheet.getRow(0);
            if (header == null) {
                result.headerErrors.add("文件为空");
                return result;
            }

            // ---- 表头：列可乱序，按名称（去首尾空白）索引 ----
            Map<String, Integer> colIndex = new LinkedHashMap<>();
            for (int c = 0; c < header.getLastCellNum(); c++) {
                Cell cell = header.getCell(c);
                if (cell == null) {
                    continue;
                }
                String name = formatter.formatCellValue(cell).trim();
                if (!name.isEmpty()) {
                    colIndex.putIfAbsent(name, c);
                }
            }
            if (!colIndex.containsKey(COL_NAME)) {
                result.headerErrors.add("缺少必需列：" + COL_NAME);
            }
            if (!colIndex.containsKey(COL_PRICE)) {
                result.headerErrors.add("缺少必需列：" + COL_PRICE);
            }
            if (!result.headerErrors.isEmpty()) {
                log.warn("菜品导入表头校验失败：{}", result.headerErrors);
                return result;
            }

            // ---- 数据行 ----
            Set<String> seenNames = new HashSet<>();
            int dataRowCount = 0;
            for (int r = 1; r <= sheet.getLastRowNum(); r++) {
                Row row = sheet.getRow(r);
                if (isBlankRow(row, formatter)) {
                    continue;
                }
                if (dataRowCount >= MAX_ROWS) {
                    result.truncated = true;
                    break;
                }
                dataRowCount++;
                int rowNum = r + 1;

                String rawName = cellValue(row, colIndex, COL_NAME, formatter);
                String rawPrice = cellValue(row, colIndex, COL_PRICE, formatter);
                List<String> reasons = new ArrayList<>();

                // 名称：空 / 超长 / 与库重名 / 文件内重名（保留第一条）
                if (rawName.isEmpty()) {
                    reasons.add(ERR_NAME_EMPTY);
                } else if (rawName.length() > MAX_NAME_LENGTH) {
                    reasons.add(ERR_NAME_TOO_LONG);
                } else if (names.contains(rawName)) {
                    reasons.add(ERR_NAME_EXISTS);
                } else if (!seenNames.add(rawName)) {
                    reasons.add(ERR_NAME_DUPLICATE_IN_FILE);
                }

                // 价格：必填，0-99999 的数字
                BigDecimal price = null;
                if (rawPrice.isEmpty()) {
                    reasons.add(ERR_PRICE);
                } else {
                    try {
                        BigDecimal parsed = new BigDecimal(rawPrice);
                        if (parsed.compareTo(MIN_PRICE) < 0 || parsed.compareTo(MAX_PRICE) > 0) {
                            reasons.add(ERR_PRICE);
                        } else {
                            price = parsed;
                        }
                    } catch (NumberFormatException ex) {
                        reasons.add(ERR_PRICE);
                    }
                }

                // 可选数值列：非空但非法时只记该列的错误
                Integer calories = parseInteger(cellValue(row, colIndex, COL_CALORIES, formatter),
                        ERR_CALORIES, reasons);
                BigDecimal protein = parseDecimal(cellValue(row, colIndex, COL_PROTEIN, formatter),
                        ERR_PROTEIN, reasons);
                BigDecimal fat = parseDecimal(cellValue(row, colIndex, COL_FAT, formatter),
                        ERR_FAT, reasons);
                BigDecimal carbohydrate = parseDecimal(cellValue(row, colIndex, COL_CARBOHYDRATE, formatter),
                        ERR_CARBOHYDRATE, reasons);
                Integer stock = parseInteger(cellValue(row, colIndex, COL_STOCK, formatter),
                        ERR_STOCK, reasons);

                // 状态：1=上架 / 0=下架，缺省 1
                String rawStatus = cellValue(row, colIndex, COL_STATUS, formatter);
                Integer status = 1;
                if (!rawStatus.isEmpty()) {
                    Integer parsedStatus = parseInteger(rawStatus, ERR_STATUS, reasons);
                    if (parsedStatus != null) {
                        if (parsedStatus == 0 || parsedStatus == 1) {
                            status = parsedStatus;
                        } else {
                            reasons.add(ERR_STATUS);
                        }
                    }
                }

                if (!reasons.isEmpty()) {
                    for (String reason : reasons) {
                        result.errorRows.add(new ErrorRow(rowNum, reason, rawName));
                    }
                    continue;
                }

                Dish dish = new Dish();
                dish.setName(rawName);
                dish.setPrice(price);
                dish.setCategory(emptyToNull(cellValue(row, colIndex, COL_CATEGORY, formatter)));
                dish.setTaste(emptyToNull(cellValue(row, colIndex, COL_TASTE, formatter)));
                dish.setSuitablePeople(emptyToNull(cellValue(row, colIndex, COL_SUITABLE_PEOPLE, formatter)));
                dish.setScene(emptyToNull(cellValue(row, colIndex, COL_SCENE, formatter)));
                dish.setTags(emptyToNull(cellValue(row, colIndex, COL_TAGS, formatter)));
                dish.setIngredients(emptyToNull(normalizeIngredients(
                        cellValue(row, colIndex, COL_INGREDIENTS, formatter))));
                dish.setImageUrl(emptyToNull(cellValue(row, colIndex, COL_IMAGE_URL, formatter)));
                dish.setDescription(emptyToNull(cellValue(row, colIndex, COL_DESCRIPTION, formatter)));
                dish.setCalories(calories);
                dish.setProtein(protein);
                dish.setFat(fat);
                dish.setCarbohydrate(carbohydrate);
                dish.setStock(stock);
                dish.setStatus(status);
                result.validRows.add(new ParsedRow(rowNum, dish));
            }

            result.totalRows = dataRowCount;
            log.info("菜品导入解析完成：共 {} 行，通过 {}，错误 {} 条，截断={}",
                    result.totalRows, result.validRows.size(), result.errorRows.size(), result.truncated);
            return result;
        } catch (Exception ex) {
            // 文件损坏 / 非 xlsx / 加密 / IO 异常：统一降级为文件级错误，绝不向上抛
            log.warn("菜品导入文件解析失败：{}", ex.toString());
            result.validRows.clear();
            result.errorRows.clear();
            result.headerErrors.clear();
            result.totalRows = 0;
            result.truncated = false;
            result.headerErrors.add("文件无法解析：" + ex.getMessage());
            return result;
        }
    }

    /** 读单元格文本并 trim；列不存在或单元格为空返回空串。 */
    private static String cellValue(Row row, Map<String, Integer> colIndex, String column,
                                    DataFormatter formatter) {
        Integer idx = colIndex.get(column);
        if (idx == null || row == null) {
            return "";
        }
        Cell cell = row.getCell(idx);
        if (cell == null) {
            return "";
        }
        return formatter.formatCellValue(cell).trim();
    }

    /** 整行所有单元格均为空（或行不存在）视为空行。 */
    private static boolean isBlankRow(Row row, DataFormatter formatter) {
        if (row == null) {
            return true;
        }
        for (int c = row.getFirstCellNum(); c < row.getLastCellNum(); c++) {
            Cell cell = row.getCell(c);
            if (cell != null && !formatter.formatCellValue(cell).trim().isEmpty()) {
                return false;
            }
        }
        return true;
    }

    /** 解析可选整数列；空串返回 null，非法时登记错误并返回 null。 */
    private static Integer parseInteger(String raw, String errorMessage, List<String> reasons) {
        if (raw.isEmpty()) {
            return null;
        }
        try {
            return new BigDecimal(raw).intValueExact();
        } catch (NumberFormatException | ArithmeticException ex) {
            reasons.add(errorMessage);
            return null;
        }
    }

    /** 解析可选小数列；空串返回 null，非法时登记错误并返回 null。 */
    private static BigDecimal parseDecimal(String raw, String errorMessage, List<String> reasons) {
        if (raw.isEmpty()) {
            return null;
        }
        try {
            return new BigDecimal(raw);
        } catch (NumberFormatException ex) {
            reasons.add(errorMessage);
            return null;
        }
    }

    /** 空串转 null，便于入库时保持 NULL 语义。 */
    private static String emptyToNull(String value) {
        return value == null || value.isEmpty() ? null : value;
    }

    /** 配料归一化：中文逗号统一为英文逗号并去掉多余空白。 */
    private static String normalizeIngredients(String value) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        String[] parts = value.replace('，', ',').split(",");
        List<String> kept = new ArrayList<>();
        for (String part : parts) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                kept.add(trimmed);
            }
        }
        return String.join(",", kept);
    }
}
