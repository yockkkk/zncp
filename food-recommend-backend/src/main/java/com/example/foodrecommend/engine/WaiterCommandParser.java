package com.example.foodrecommend.engine;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.entity.StoreTable;
import com.example.foodrecommend.mapper.StoreTableMapper;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Component
public class WaiterCommandParser {

    private final StoreTableMapper storeTableMapper;

    // 意图正则
    private static final Pattern DIRTY_TABLES_PATTERN = Pattern.compile(".*(待清台|待清理|要清台|要清理|清台桌位|待清|需要清台).*");
    private static final Pattern RUSH_ORDER_PATTERN = Pattern.compile(".*(催一下|催单|催下|加急|催菜|催).*");
    private static final Pattern TRANSFER_TABLE_PATTERN = Pattern.compile("(?:把|将)?\\s*([A-Za-z0-9一二两三四五六七八九十]+号?桌?)\\s*(?:换到|换至|转到|转至|换成|转移到)\\s*([A-Za-z0-9一二两三四五六七八九十]+号?桌?)");
    private static final Pattern ABNORMAL_CLEAR_PATTERN = Pattern.compile(".*(?:审批|批准|同意)?\\s*([A-Za-z0-9一二两三四五六七八九十]+号?桌?)\\s*(?:的)?\\s*异常清台.*");
    private static final Pattern OCCUPIED_TABLES_PATTERN = Pattern.compile(".*(就餐中|占用桌位|在吃|就餐桌位).*");
    private static final Pattern IDLE_TABLES_PATTERN = Pattern.compile(".*(空闲桌位|空桌|没人的桌).*");

    // 桌号提取正则
    private static final Pattern TABLE_EXTRACT_PATTERN = Pattern.compile("([A-Za-z]?\\d{1,3}|[一二两三四五六七八九十]+)号?桌|([a-zA-Z]\\d{1,3})");

    public WaiterCommandParser(StoreTableMapper storeTableMapper) {
        this.storeTableMapper = storeTableMapper;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ParsedCommand {
        private String intent;
        private String rawText;
        private Long tableId;
        private String tableNumber;
        private Long fromTableId;
        private String fromTableNumber;
        private Long toTableId;
        private String toTableNumber;
        private Integer targetStatus;
        private String reason;
    }

    public ParsedCommand parse(Long storeId, String text) {
        if (text == null || text.trim().isEmpty()) {
            return ParsedCommand.builder().intent("UNKNOWN").rawText(text).build();
        }
        String clean = text.trim();

        // 1. 换桌指令检测: "把2号桌换到5号桌", "A02换到A05"
        Matcher transferMatcher = TRANSFER_TABLE_PATTERN.matcher(clean);
        if (transferMatcher.find()) {
            String fromRaw = transferMatcher.group(1);
            String toRaw = transferMatcher.group(2);
            StoreTable fromTable = resolveTable(storeId, fromRaw);
            StoreTable toTable = resolveTable(storeId, toRaw);
            return ParsedCommand.builder()
                    .intent("TABLE_TRANSFER")
                    .rawText(clean)
                    .fromTableId(fromTable != null ? fromTable.getId() : null)
                    .fromTableNumber(fromTable != null ? fromTable.getTableNumber() : fromRaw)
                    .toTableId(toTable != null ? toTable.getId() : null)
                    .toTableNumber(toTable != null ? toTable.getTableNumber() : toRaw)
                    .build();
        }

        // 2. 审批异常清台: "审批A02异常清台", "A02异常清台"
        Matcher abnMatcher = ABNORMAL_CLEAR_PATTERN.matcher(clean);
        if (abnMatcher.find()) {
            String tableRaw = abnMatcher.group(1);
            StoreTable table = resolveTable(storeId, tableRaw);
            return ParsedCommand.builder()
                    .intent("ABNORMAL_CLEAR")
                    .rawText(clean)
                    .tableId(table != null ? table.getId() : null)
                    .tableNumber(table != null ? table.getTableNumber() : tableRaw)
                    .build();
        }

        // 3. 待清台过滤: "查看所有待清台桌位", "待清台桌位"
        if (DIRTY_TABLES_PATTERN.matcher(clean).matches()) {
            return ParsedCommand.builder()
                    .intent("FILTER_DIRTY_TABLES")
                    .rawText(clean)
                    .targetStatus(2)
                    .build();
        }

        // 4. 催单指令: "催一下3号桌所有未上菜品", "给A03催单"
        if (RUSH_ORDER_PATTERN.matcher(clean).matches()) {
            String tableRaw = extractFirstTableNumber(clean);
            StoreTable table = resolveTable(storeId, tableRaw);
            return ParsedCommand.builder()
                    .intent("RUSH_TABLE_ORDERS")
                    .rawText(clean)
                    .tableId(table != null ? table.getId() : null)
                    .tableNumber(table != null ? table.getTableNumber() : tableRaw)
                    .build();
        }

        // 5. 查看就餐中桌位
        if (OCCUPIED_TABLES_PATTERN.matcher(clean).matches()) {
            return ParsedCommand.builder()
                    .intent("QUERY_TABLES")
                    .targetStatus(1)
                    .rawText(clean)
                    .build();
        }

        // 6. 查看空闲桌位
        if (IDLE_TABLES_PATTERN.matcher(clean).matches()) {
            return ParsedCommand.builder()
                    .intent("QUERY_TABLES")
                    .targetStatus(0)
                    .rawText(clean)
                    .build();
        }

        return ParsedCommand.builder()
                .intent("UNKNOWN")
                .rawText(clean)
                .build();
    }

    /** 提取文本中出现的第一个桌号字符串 */
    private String extractFirstTableNumber(String text) {
        Matcher matcher = TABLE_EXTRACT_PATTERN.matcher(text);
        if (matcher.find()) {
            return matcher.group(0);
        }
        return null;
    }

    /** 智能多模式桌位解析：支持 "3", "3号桌", "A03", "A3", "三号桌" 等与数据库 store_table 对齐 */
    public StoreTable resolveTable(Long storeId, String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return null;
        }
        Long targetStoreId = storeId != null ? storeId : 1L;
        String s = raw.trim().replaceAll("[号桌]", "");

        // 中文数字转换
        s = s.replace("一", "1").replace("二", "2").replace("两", "2")
             .replace("三", "3").replace("四", "4").replace("五", "5")
             .replace("六", "6").replace("七", "7").replace("八", "8")
             .replace("九", "9").replace("十", "10");

        List<StoreTable> tables = storeTableMapper.selectList(
                new LambdaQueryWrapper<StoreTable>().eq(StoreTable::getStoreId, targetStoreId));
        if (tables == null || tables.isEmpty()) {
            return null;
        }

        // 1. 完全精确匹配 tableNumber (大小写不敏感)
        for (StoreTable t : tables) {
            if (t.getTableNumber().equalsIgnoreCase(s)) {
                return t;
            }
        }

        // 2. 补前缀 A0 匹配：如 "3" -> "A03"
        String paddedA = "A0" + s;
        for (StoreTable t : tables) {
            if (t.getTableNumber().equalsIgnoreCase(paddedA)) {
                return t;
            }
        }

        // 3. 匹配 ID
        try {
            Long id = Long.parseLong(s);
            for (StoreTable t : tables) {
                if (t.getId().equals(id)) {
                    return t;
                }
            }
        } catch (NumberFormatException ignored) {}

        // 4. 包含匹配 (例如 A03 包含 3)
        for (StoreTable t : tables) {
            if (t.getTableNumber().toLowerCase().endsWith(s.toLowerCase())) {
                return t;
            }
        }

        return null;
    }
}
