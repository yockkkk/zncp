package com.example.foodrecommend.engine;

import com.example.foodrecommend.config.AiModelConfig;
import com.example.foodrecommend.dto.CustomerOrderItemDTO;
import com.example.foodrecommend.dto.WaiterOrderDTO;
import com.example.foodrecommend.dto.copilot.*;
import com.example.foodrecommend.entity.Dish;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Component
@RequiredArgsConstructor
public class AgentB1CustomerCopilotEngine {

    private final AiModelConfig aiModelConfig;
    private final OkHttpClient httpClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * 主分析调度：先处理挂起的多轮澄清，再检查后厨拦截，再尝试模型解析，若不可用自动进入确定性规则引擎
     */
    public CustomerCopilotChatResponse analyze(
            CustomerCopilotChatRequest request,
            List<Dish> availableDishes,
            List<WaiterOrderDTO> activeOrders) {

        String userMsg = request.getMessage().trim();

        // 1. 若存在上一轮澄清上下文，先尝试根据用户回复解决缺失槽位
        if (request.getClarificationContext() != null && request.getClarificationContext().getMissingSlot() != null) {
            CustomerCopilotChatResponse resolved = resolveClarification(request, availableDishes);
            if (resolved != null) {
                return resolved;
            }
        }

        // 2. 检查后厨拦截防卫 (Submitted Order Phase Guard)
        // 顾客要求退菜、减少已提交后厨的菜品时，拦截为 DISH_RETURN_REQUEST
        CustomerCopilotChatResponse guardResponse = checkSubmittedOrderGuard(userMsg, request.getCart(), activeOrders, availableDishes);
        if (guardResponse != null) {
            return guardResponse;
        }

        // 2.5 检查店内呼叫与桌面服务协助 (SERVICE_ASSISTANCE: 倒水/纸巾/餐具/打包/呼叫服务员/WiFi)
        CustomerCopilotChatResponse serviceResponse = checkServiceAssistance(request, userMsg);
        if (serviceResponse != null) {
            return serviceResponse;
        }

        // 2.6 检查健康与特殊体质/身体不适咨询 (HEALTH_DIETARY_ADVISORY)
        CustomerCopilotChatResponse healthResponse = checkHealthDietaryAdvisory(userMsg, availableDishes);
        if (healthResponse != null) {
            return healthResponse;
        }

        // 3. 尝试使用 LLM 进行意图与槽位抽取（降级保护）
        CustomerCopilotChatResponse llmResponse = tryLlmAnalyze(request, availableDishes, activeOrders);
        if (llmResponse != null) {
            return llmResponse;
        }

        // 4. 离线/模型不可用时的确定性规则兜底 (保证 100% 可靠性与测试稳定性)
        return deterministicRuleAnalyze(request, availableDishes, activeOrders);
    }

    /**
     * 解决多轮澄清槽位回填
     */
    private CustomerCopilotChatResponse resolveClarification(
            CustomerCopilotChatRequest request,
            List<Dish> availableDishes) {

        ClarificationContextDTO ctx = request.getClarificationContext();
        String answer = request.getMessage().trim();
        String missingSlot = ctx.getMissingSlot();

        if ("TEMPERATURE".equalsIgnoreCase(missingSlot)) {
            String tempSpec = answer.contains("冰") ? "冰镇" : (answer.contains("常温") ? "常温" : "去冰");
            Dish targetDish = findDishByName(ctx.getCandidateDishName(), availableDishes);
            if (targetDish == null && ctx.getCandidateDishId() != null) {
                targetDish = findDishById(ctx.getCandidateDishId(), availableDishes);
            }
            if (targetDish != null) {
                int delta = ctx.getCandidateQuantity() != null ? ctx.getCandidateQuantity() : 1;
                boolean isAutoOrder = isAutoOrderIntent(answer) || isAutoOrderIntent(ctx.getOriginalQuery());
                CopilotActionCardDTO card = buildCartActionCard(targetDish, delta, request.getCart(), tempSpec);
                if (isAutoOrder) {
                    card.setAutoSubmit(true);
                    card.setAction("CART_ADD_AND_SUBMIT");
                    card.setConfirmText("确认点单并提交");
                    card.setConfirmPrompt("已为您添加 " + card.getDelta() + " 份【" + targetDish.getName() + "】并自动提交点单。");
                } else {
                    card.setAutoSubmit(false);
                }
                List<String> actionTrace = buildActionTrace(targetDish.getName(), card.getDelta(), isAutoOrder);
                return CustomerCopilotChatResponse.builder()
                        .reply("已为您选好 " + tempSpec + " " + targetDish.getName() + "，请确认加入购物车：")
                        .intent(CustomerCopilotIntent.CART_MUTATION.name())
                        .actionCard(card)
                        .actionTrace(actionTrace)
                        .suggestionChips(List.of("确认添加", "取消"))
                        .build();
            }
        } else if ("SPICE_LEVEL".equalsIgnoreCase(missingSlot)) {
            String spice = answer.contains("特辣") ? "特辣" : (answer.contains("中辣") ? "中辣" : "微辣");
            Dish targetDish = findDishByName(ctx.getCandidateDishName(), availableDishes);
            if (targetDish != null) {
                int delta = ctx.getCandidateQuantity() != null ? ctx.getCandidateQuantity() : 1;
                CopilotActionCardDTO card = buildCartActionCard(targetDish, delta, request.getCart(), spice);
                return CustomerCopilotChatResponse.builder()
                        .reply("已为您标注 " + spice + " 口味，请确认修改：")
                        .intent(CustomerCopilotIntent.CART_MUTATION.name())
                        .actionCard(card)
                        .suggestionChips(List.of("确认修改", "取消"))
                        .build();
            }
        } else if ("DISH_CHOICE".equalsIgnoreCase(missingSlot)) {
            Dish matched = findDishByName(answer, availableDishes);
            if (matched != null) {
                int delta = ctx.getCandidateQuantity() != null ? ctx.getCandidateQuantity() : 1;
                boolean isAutoOrder = isAutoOrderIntent(answer) || isAutoOrderIntent(ctx.getOriginalQuery());
                CopilotActionCardDTO card = buildCartActionCard(matched, delta, request.getCart(), "标准份");
                if (isAutoOrder) {
                    card.setAutoSubmit(true);
                    card.setAction("CART_ADD_AND_SUBMIT");
                    card.setConfirmText("确认点单并提交");
                    card.setConfirmPrompt("已为您添加 " + card.getDelta() + " 份【" + matched.getName() + "】并自动提交点单。");
                } else {
                    card.setAutoSubmit(false);
                }
                List<String> actionTrace = buildActionTrace(matched.getName(), card.getDelta(), isAutoOrder);
                return CustomerCopilotChatResponse.builder()
                        .reply("为您找到【" + matched.getName() + "】，请确认是否加入购物车：")
                        .intent(CustomerCopilotIntent.CART_MUTATION.name())
                        .actionCard(card)
                        .actionTrace(actionTrace)
                        .suggestionChips(List.of("确认加入", "取消"))
                        .build();
            }
        }

        return null;
    }

    /**
     * 后厨已提交订单拦截防卫
     */
    private CustomerCopilotChatResponse checkSubmittedOrderGuard(
            String message,
            List<CustomerCartItemDTO> cart,
            List<WaiterOrderDTO> activeOrders,
            List<Dish> availableDishes) {

        boolean expressesReduction = message.contains("退") || message.contains("不要") || message.contains("减") || message.contains("撤") || message.contains("取消");
        if (!expressesReduction || activeOrders == null || activeOrders.isEmpty()) {
            return null;
        }

        // 提取提到的菜品名称
        for (WaiterOrderDTO order : activeOrders) {
            if ("COMPLETED".equalsIgnoreCase(order.getStatus()) || "CANCELLED".equalsIgnoreCase(order.getStatus())) {
                continue;
            }
            if (order.getItems() == null) continue;

            for (CustomerOrderItemDTO item : order.getItems()) {
                if (item.getName() == null) continue;
                String itemName = item.getName();
                String cleanName = itemName.replaceAll("^(精品|招牌|特色|炭烤|秘制|清炒|农家|正宗|经典)", "");
                if (message.contains(itemName) || (cleanName.length() >= 2 && message.contains(cleanName))) {
                    int cartQty = getCartQty(cart, item.getDishId());
                    // 如果购物车内没有该菜品，或者用户明确提到了"退菜/刚刚点的/已点/后厨"
                    if (cartQty == 0 || message.contains("退") || message.contains("刚点") || message.contains("已点")) {
                        int returnQty = parseQuantity(message, 1);
                        BigDecimal price = item.getPrice() != null ? item.getPrice() : BigDecimal.ZERO;
                        BigDecimal refund = price.multiply(BigDecimal.valueOf(returnQty));

                        String orderDesc = "PENDING".equalsIgnoreCase(order.getStatus()) ? "后厨待备菜" :
                                ("CONFIRMED".equalsIgnoreCase(order.getStatus()) ? "后厨制作中" : "已上菜就餐中");

                        CopilotActionCardDTO card = CopilotActionCardDTO.builder()
                                .type("ACTION_CARD")
                                .action("DISH_RETURN_REQUEST")
                                .cardId("ret_" + System.currentTimeMillis() + "_" + order.getId() + "_" + item.getDishId())
                                .dishId(item.getDishId())
                                .dishName(item.getName())
                                .orderId(order.getId())
                                .orderStatus(order.getStatus())
                                .orderStatusDesc(orderDesc)
                                .currentQty(item.getQuantity())
                                .delta(-returnQty)
                                .targetQty(Math.max(0, item.getQuantity() - returnQty))
                                .unitPrice(price)
                                .refundAmount(refund)
                                .requireConfirm(true)
                                .confirmText("向服务员申请退菜")
                                .cancelText("暂不退菜")
                                .confirmPrompt("该菜品已属于已提交批次（订单 #" + order.getId() + "），需服务员向后厨核实并审批。")
                                .reason("顾客通过AI专属管家申请退菜")
                                .build();

                        return CustomerCopilotChatResponse.builder()
                                .reply("【" + item.getName() + "】已处于 " + orderDesc + " 阶段，无法直接从购物车中移除。已为您生成退菜申请卡片，点击确认后将即刻通知负责服务员：")
                                .intent(CustomerCopilotIntent.SUBMITTED_ORDER_GUARD.name())
                                .actionCard(card)
                                .suggestionChips(List.of("向服务员申请退菜", "暂不退菜"))
                                .build();
                    }
                }
            }
        }

        return null;
    }

    /**
     * 确定性规则引擎分析（覆盖全系统业务、槽位澄清与明确业务边界）
     */
    private CustomerCopilotChatResponse deterministicRuleAnalyze(
            CustomerCopilotChatRequest request,
            List<Dish> availableDishes,
            List<WaiterOrderDTO> activeOrders) {

        String msg = request.getMessage().trim();

        // 1. 越界与非餐饮请求友好边界兜底 (OUT_OF_SCOPE_FALLBACK)
        // 涵盖：天气、股票、写代码、诗歌、电影、音乐、机票、火车票、打车、酒店、游戏、闲聊、外部生活服务等
        if (msg.contains("天气") || msg.contains("股票") || msg.contains("写代码") || msg.contains("写诗") || msg.contains("作诗")
                || msg.contains("你是谁") || msg.contains("飞机") || msg.contains("火车") || msg.contains("机票") || msg.contains("酒店")
                || msg.contains("买票") || msg.contains("电影") || msg.contains("游戏") || (msg.contains("北京") && !msg.contains("烤鸭")) || msg.contains("打车")
                || msg.contains("快递") || msg.contains("算命") || msg.contains("翻译") || msg.contains("新闻")) {
            return CustomerCopilotChatResponse.builder()
                    .reply("抱歉，我是您的堂食点餐管家，专注于帮您选菜配餐、管理购物车、呼叫服务员、后厨催单或查询账单进度。本系统暂无此项业务哦~ 请问需要为您推荐本店招牌菜或查看购物车吗？")
                    .intent(CustomerCopilotIntent.OUT_OF_SCOPE_FALLBACK.name())
                    .suggestionChips(List.of("减1份五花肉", "推荐招牌菜", "呼叫服务员", "清空购物车"))
                    .build();
        }

        // 2. 清空购物车 (CART_MUTATION: CLEAR)
        if (msg.contains("清空购物车") || msg.contains("全都不要了") || msg.contains("清空选菜") || msg.contains("重选")) {
            CopilotActionCardDTO clearCard = CopilotActionCardDTO.builder()
                    .type("ACTION_CARD")
                    .action("CART_CLEAR")
                    .cardId("act_clear_" + System.currentTimeMillis())
                    .requireConfirm(true)
                    .confirmText("确认清空购物车")
                    .cancelText("保留选菜")
                    .confirmPrompt("确认要清空当前购物车中的所有已选菜品吗？")
                    .build();

            return CustomerCopilotChatResponse.builder()
                    .reply("已为您准备清空购物车，点击下方卡片确认即可重置：")
                    .intent(CustomerCopilotIntent.CART_MUTATION.name())
                    .actionCard(clearCard)
                    .suggestionChips(List.of("确认清空购物车", "暂不清空"))
                    .build();
        }

        // 3. 购物车状态与明细查询 (CART_QUERY)
        // 例如："购物车有什么", "选了多少钱", "一共几道菜", "购物车明细", "看看我点了什么菜"
        if ((msg.contains("购物车") || msg.contains("选了什么") || msg.contains("点了什么菜") || msg.contains("已选")
                || msg.contains("一共多少钱") || msg.contains("消费了多少钱") || msg.contains("购物车明细"))
                && !msg.contains("加") && !msg.contains("减") && !msg.contains("退") && !msg.contains("清空")) {
            List<CustomerCartItemDTO> cart = request.getCart();
            if (cart == null || cart.isEmpty()) {
                return CustomerCopilotChatResponse.builder()
                        .reply("当前购物车空空如也，您可以直接吩咐我“来一份招牌菜”或选择推荐菜品加入购物车~")
                        .intent(CustomerCopilotIntent.CART_QUERY.name())
                        .suggestionChips(List.of("推荐招牌菜", "有哪些不辣的菜", "呼叫服务员"))
                        .build();
            }
            int totalQty = cart.stream().mapToInt(c -> c.getQuantity() != null ? c.getQuantity() : 0).sum();
            BigDecimal totalAmt = cart.stream()
                    .map(c -> (c.getPrice() != null ? c.getPrice() : BigDecimal.ZERO).multiply(BigDecimal.valueOf(c.getQuantity() != null ? c.getQuantity() : 1)))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            StringBuilder sb = new StringBuilder();
            sb.append("当前购物车共有 ").append(totalQty).append(" 份菜品，总计 ¥").append(String.format("%.2f", totalAmt)).append("：\n");
            for (CustomerCartItemDTO item : cart) {
                sb.append("• ").append(item.getName()).append(" × ").append(item.getQuantity())
                        .append(" (¥").append(item.getPrice()).append("/份)\n");
            }
            sb.append("您可以直接吩咐我调整某道菜数量（如“减1份五花肉”），或直接在页面右下角提交点单！");

            return CustomerCopilotChatResponse.builder()
                    .reply(sb.toString().trim())
                    .intent(CustomerCopilotIntent.CART_QUERY.name())
                    .suggestionChips(List.of("清空购物车", "我要买单", "呼叫服务员"))
                    .build();
        }

        // 4. 订单与出餐制作进度查询 (ORDER_STATUS_QUERY)
        // 例如："做好了吗", "菜齐了吗", "催单", "催一下", "后厨进度", "出餐", "菜怎么还没上", "快点上菜"
        if (msg.contains("做好了吗") || msg.contains("菜齐了吗") || msg.contains("催单") || msg.contains("催一下")
                || msg.contains("后厨进度") || msg.contains("出餐") || msg.contains("菜怎么还没上") || msg.contains("等很久了")
                || msg.contains("快点上菜") || (msg.contains("已点") && msg.contains("单"))) {
            if (activeOrders == null || activeOrders.isEmpty()) {
                return CustomerCopilotChatResponse.builder()
                        .reply("您当前桌位暂未提交后厨订单哦~ 选好菜品后点击【提交点单】即可送入后厨烹饪制作！")
                        .intent(CustomerCopilotIntent.ORDER_STATUS_QUERY.name())
                        .suggestionChips(List.of("查看购物车", "推荐招牌菜", "呼叫服务员"))
                        .build();
            }
            StringBuilder sb = new StringBuilder();
            sb.append("您所在的 ").append(request.getTableNumber() != null ? request.getTableNumber() : "当前").append(" 桌已提交订单出餐进度如下：\n");
            for (WaiterOrderDTO o : activeOrders) {
                String stText = "PENDING".equalsIgnoreCase(o.getStatus()) ? "后厨待备菜" :
                        ("CONFIRMED".equalsIgnoreCase(o.getStatus()) ? "后厨制作中" : "已出餐送达");
                sb.append("• 订单 #").append(o.getId()).append("（").append(stText).append("）：");
                if (o.getItems() != null) {
                    List<String> names = o.getItems().stream().map(i -> i.getName() + "×" + i.getQuantity()).toList();
                    sb.append(String.join("、", names));
                }
                sb.append("\n");
            }
            sb.append("已为您向后厨服务台加急催促出餐，请您稍候片刻~");
            return CustomerCopilotChatResponse.builder()
                    .reply(sb.toString().trim())
                    .intent(CustomerCopilotIntent.ORDER_STATUS_QUERY.name())
                    .suggestionChips(List.of("加水", "我要买单", "呼叫服务员"))
                    .build();
        }

        // 5. 结账与买单服务 (CHECKOUT_QUERY)
        // 例如："买单", "结账", "我要买单", "付款", "算账", "结算"
        if (msg.contains("买单") || msg.contains("结账") || msg.contains("我要买单") || msg.contains("付款")
                || msg.contains("算账") || msg.contains("结算")) {
            BigDecimal totalSpent = BigDecimal.ZERO;
            if (activeOrders != null) {
                for (WaiterOrderDTO o : activeOrders) {
                    if (o.getItems() != null) {
                        for (CustomerOrderItemDTO it : o.getItems()) {
                            BigDecimal p = it.getPrice() != null ? it.getPrice() : BigDecimal.ZERO;
                            int q = it.getQuantity() != null ? it.getQuantity() : 1;
                            totalSpent = totalSpent.add(p.multiply(BigDecimal.valueOf(q)));
                        }
                    }
                }
            }
            String amtStr = totalSpent.compareTo(BigDecimal.ZERO) > 0 ? "，当前累计消费 ¥" + String.format("%.2f", totalSpent) : "";
            return CustomerCopilotChatResponse.builder()
                    .reply("收到您的买单诉求" + amtStr + "！待后厨菜品全部出餐上齐后，您可在页面下方点击【立即买单】在线支付，或稍候由值班服务员为您送上账单与扫码收银台。")
                    .intent(CustomerCopilotIntent.CHECKOUT_QUERY.name())
                    .suggestionChips(List.of("我要评价菜品", "呼叫服务员", "打包剩菜"))
                    .build();
        }

        // 6. 就餐后菜品评价反馈 (REVIEW_FEEDBACK)
        // 例如："我要评价", "评价菜品", "给个好评", "差评", "太咸", "很好吃", "味道好"
        if (msg.contains("评价") || msg.contains("打分") || msg.contains("好评") || msg.contains("差评")
                || msg.contains("不好吃") || msg.contains("太咸") || msg.contains("太淡") || msg.contains("很好吃")) {
            return CustomerCopilotChatResponse.builder()
                    .reply("感谢您的宝贵用餐反馈！消费结账完成后，您可以在订单列表中为每一道菜打分并留言。系统多智能体将自动提取风味标签（如“咸鲜爽口”、“过咸”），融合14天时间衰减权重更新菜品动态标签，并实时向主厨反馈改良建议！")
                    .intent(CustomerCopilotIntent.REVIEW_FEEDBACK.name())
                    .suggestionChips(List.of("推荐招牌菜", "呼叫服务员", "我要买单"))
                    .build();
        }

        // 7. 店内呼叫与餐桌服务协助 (SERVICE_ASSISTANCE)
        // 例如："加水", "倒水", "餐巾纸", "筷子", "WiFi密码", "打包盒", "呼叫服务员"
        CustomerCopilotChatResponse ruleServiceResp = checkServiceAssistance(request, msg);
        if (ruleServiceResp != null) {
            return ruleServiceResp;
        }

        // 8. 菜品单品信息/价格咨询 (DISH_INQUIRY)
        // 例如："五花肉多少钱", "西瓜汁怎么卖", "有水煮鱼吗", "红烧肉有什么配料", "番茄炒蛋热量高吗"
        if (msg.contains("多少钱") || msg.contains("怎么卖") || msg.contains("有吗") || msg.contains("有没有")
                || msg.contains("配料") || msg.contains("原料") || msg.contains("热量") || msg.contains("卡路里")) {
            Dish matched = matchDishFromText(msg, availableDishes, request.getCart());
            if (matched != null) {
                StringBuilder sb = new StringBuilder();
                sb.append("【").append(matched.getName()).append("】单价为 ¥").append(matched.getPrice())
                        .append("，属于【").append(matched.getCategory() != null ? matched.getCategory() : "特色菜").append("】品类。");
                if (matched.getTaste() != null) sb.append("口味风格：").append(matched.getTaste()).append("。");
                if (matched.getCalories() != null) sb.append("热量约 ").append(matched.getCalories()).append(" kcal。");
                if (matched.getDescription() != null && !matched.getDescription().isEmpty()) {
                    sb.append("菜品特色：").append(matched.getDescription());
                }
                sb.append(" 您可以直接说“来一份").append(matched.getName()).append("”加入购物车！");

                return CustomerCopilotChatResponse.builder()
                        .reply(sb.toString())
                        .intent(CustomerCopilotIntent.DISH_INQUIRY.name())
                        .suggestionChips(List.of("来一份" + matched.getName(), "查看购物车", "推荐其他菜"))
                        .build();
            }
        }

        // 9. 模糊菜名多歧义识别与多轮追问 (CLARIFICATION_NEEDED)
        // 用户仅说 "来份鸡" / "点个鱼" / "来份肉" / "要份面" 等粗粒度品类
        CustomerCopilotChatResponse ambiguityCheck = checkAmbiguousDishChoice(msg, availableDishes);
        if (ambiguityCheck != null) {
            return ambiguityCheck;
        }

        // 9.5 泛就餐咨询与主厨营养搭配推荐 ("怎么吃", "今天吃什么", "吃点啥好", "吃什么", "有什么好吃的")
        boolean isGeneralDiningInquiry = msg.contains("怎么吃") || msg.contains("吃什么") || msg.contains("今天吃啥")
                || msg.contains("吃点啥") || msg.contains("不知道吃什么") || msg.contains("吃啥") || msg.contains("怎么点")
                || msg.contains("有什么好吃的") || msg.contains("吃点什么") || msg.contains("怎么配") || msg.contains("搭配")
                || msg.equals("吃") || msg.equals("吃饭");
        if (isGeneralDiningInquiry) {
            return handleGeneralDiningConsultation(msg, availableDishes);
        }

        // 10. 匹配菜品进行购物车变动 (CART_MUTATION)
        boolean isReduction = msg.contains("减") || msg.contains("少") || msg.contains("不要") || msg.contains("退") || msg.contains("撤") || msg.contains("取消") || msg.contains("-");
        boolean isAddition = (msg.contains("加") || msg.contains("添") || msg.contains("来") || msg.contains("要") || msg.contains("点") || msg.contains("吃") || msg.contains("+"))
                && !msg.contains("多少钱") && !msg.contains("怎么卖") && !msg.contains("做好了吗");

        Dish matchedDish = matchDishFromText(msg, availableDishes, request.getCart());
        if (matchedDish != null) {
            int delta = parseQuantityDelta(msg);
            int cartQty = getCartQty(request.getCart(), matchedDish.getId());

            if (isReduction || delta < 0) {
                // 如果是减菜，校验该菜品是否在购物车或已提交订单中
                if (cartQty <= 0) {
                    boolean inKitchen = false;
                    if (activeOrders != null) {
                        for (WaiterOrderDTO o : activeOrders) {
                            if ("COMPLETED".equalsIgnoreCase(o.getStatus()) || "CANCELLED".equalsIgnoreCase(o.getStatus())) continue;
                            if (o.getItems() != null) {
                                for (CustomerOrderItemDTO item : o.getItems()) {
                                    if (matchedDish.getId().equals(item.getDishId()) || (item.getName() != null && item.getName().contains(matchedDish.getName()))) {
                                        inKitchen = true;
                                        break;
                                    }
                                }
                            }
                            if (inKitchen) break;
                        }
                    }
                    if (!inKitchen) {
                        return CustomerCopilotChatResponse.builder()
                                .reply("您当前暂未点选【" + matchedDish.getName() + "】，请确认菜品名称~")
                                .intent(CustomerCopilotIntent.CART_MUTATION.name())
                                .actionCard(null)
                                .suggestionChips(buildAlternativeSuggestionChips(request.getCart(), availableDishes))
                                .build();
                    }
                }

                CopilotActionCardDTO card = buildCartActionCard(matchedDish, delta, request.getCart(), "标准");
                String replyMsg = "已为您找到购物车中的【" + matchedDish.getName() + "】，准备为您减去 " + Math.abs(card.getDelta()) + " 份：";
                return CustomerCopilotChatResponse.builder()
                        .reply(replyMsg)
                        .intent(CustomerCopilotIntent.CART_MUTATION.name())
                        .actionCard(card)
                        .suggestionChips(List.of(card.getConfirmText(), "暂不修改"))
                        .build();
            }

            // 增加菜品 (delta > 0)
            // 检查多轮澄清槽位：例如冷饮未指定冰热
            if (isColdDrink(matchedDish)) {
                String cleanMsg = msg.replace(matchedDish.getName(), "");
                boolean specifiedTemp = cleanMsg.contains("冰") || cleanMsg.contains("常温") || cleanMsg.contains("热");
                if (!specifiedTemp) {
                    ClarificationContextDTO ctx = ClarificationContextDTO.builder()
                            .originalQuery(msg)
                            .pendingIntent(CustomerCopilotIntent.CART_MUTATION.name())
                            .candidateDishId(matchedDish.getId())
                            .candidateDishName(matchedDish.getName())
                            .candidateQuantity(parseQuantity(msg, 1))
                            .missingSlot("TEMPERATURE")
                            .build();

                    return CustomerCopilotChatResponse.builder()
                            .reply("为您找到【" + matchedDish.getName() + "】，请问需要正常冰还是去冰？")
                            .intent(CustomerCopilotIntent.CLARIFICATION_NEEDED.name())
                            .clarificationOptions(List.of("正常冰", "常温", "去冰"))
                            .clarificationContext(ctx)
                            .suggestionChips(List.of("正常冰", "常温", "去冰"))
                            .build();
                }
            }

            int addQty = delta > 0 ? delta : 1;
            boolean isAutoOrder = isAutoOrderIntent(msg);
            CopilotActionCardDTO card = buildCartActionCard(matchedDish, addQty, request.getCart(), "标准");
            if (isAutoOrder) {
                card.setAutoSubmit(true);
                card.setAction("CART_ADD_AND_SUBMIT");
                card.setConfirmText("确认点单并提交");
                card.setConfirmPrompt("已为您添加 " + card.getDelta() + " 份【" + matchedDish.getName() + "】并自动提交点单。");
            } else {
                card.setAutoSubmit(false);
            }
            List<String> actionTrace = buildActionTrace(matchedDish.getName(), card.getDelta(), isAutoOrder);
            String replyMsg = isAutoOrder
                    ? "已为您添加 " + card.getDelta() + " 份【" + matchedDish.getName() + "】并提交点单~"
                    : "已为您添加 " + card.getDelta() + " 份【" + matchedDish.getName() + "】至购物车~";

            return CustomerCopilotChatResponse.builder()
                    .reply(replyMsg)
                    .intent(CustomerCopilotIntent.CART_MUTATION.name())
                    .actionCard(card)
                    .actionTrace(actionTrace)
                    .suggestionChips(isAutoOrder ? List.of("查看订单进度", "呼叫服务员", "我要加水") : List.of("查看购物车", "推荐其他菜", "呼叫服务员"))
                    .build();
        } else {
            // matchedDish == null
            if (isReduction) {
                String candidateName = extractCandidateDishName(msg);
                if (candidateName != null && !candidateName.isEmpty()) {
                    CustomerCartItemDTO cartItem = findCartItemByName(candidateName, request.getCart());
                    if (cartItem != null && cartItem.getQuantity() != null && cartItem.getQuantity() > 0) {
                        Dish tempDish = findDishById(cartItem.getDishId(), availableDishes);
                        if (tempDish == null) {
                            tempDish = new Dish();
                            tempDish.setId(cartItem.getDishId());
                            tempDish.setName(cartItem.getName());
                            tempDish.setPrice(cartItem.getPrice());
                        }
                        int delta = parseQuantityDelta(msg);
                        CopilotActionCardDTO card = buildCartActionCard(tempDish, delta, request.getCart(), "标准");
                        return CustomerCopilotChatResponse.builder()
                                .reply("已为您找到购物车中的【" + tempDish.getName() + "】，准备为您减去 " + Math.abs(card.getDelta()) + " 份：")
                                .intent(CustomerCopilotIntent.CART_MUTATION.name())
                                .actionCard(card)
                                .suggestionChips(List.of(card.getConfirmText(), "暂不修改"))
                                .build();
                    }
                    return CustomerCopilotChatResponse.builder()
                            .reply("您当前暂未点选【" + candidateName + "】，请确认菜品名称~")
                            .intent(CustomerCopilotIntent.CART_MUTATION.name())
                            .actionCard(null)
                            .suggestionChips(buildAlternativeSuggestionChips(request.getCart(), availableDishes))
                            .build();
                }
            } else if (isAddition) {
                String candidateName = extractCandidateDishName(msg);
                if (candidateName != null && !candidateName.isEmpty()) {
                    boolean isMultiOrDesc = candidateName.contains(",") || candidateName.contains("，") || candidateName.contains("、")
                            || candidateName.contains("一点") || candidateName.contains("实惠") || candidateName.contains("便宜")
                            || candidateName.contains("人吃") || candidateName.contains("菜");
                    if (isMultiOrDesc || msg.contains("推荐") || msg.contains("吃什么") || msg.contains("点什么")) {
                        return handleRecommendationQuery(msg, availableDishes);
                    }

                    // 检查店内是否有同系/近似在售菜品（如“红烧肉” -> “红烧排骨”）
                    Dish similarDish = null;
                    if (availableDishes != null) {
                        for (Dish d : availableDishes) {
                            if (d.getName() == null) continue;
                            if (candidateName.length() >= 2 && d.getName().contains(candidateName.substring(0, 2))) {
                                similarDish = d;
                                break;
                            }
                        }
                    }

                    if (similarDish != null) {
                        List<RecommendationCardDTO.Item> cardItems = List.of(
                                RecommendationCardDTO.Item.builder()
                                        .dishId(similarDish.getId())
                                        .name(similarDish.getName())
                                        .price(similarDish.getPrice() != null ? similarDish.getPrice() : BigDecimal.ZERO)
                                        .imageUrl(similarDish.getImageUrl() != null ? similarDish.getImageUrl() : "")
                                        .tag(similarDish.getTaste() != null ? similarDish.getTaste() : "招牌")
                                        .reason(similarDish.getDescription() != null && !similarDish.getDescription().isEmpty() ? similarDish.getDescription() : "主厨精选美味")
                                        .build()
                        );
                        RecommendationCardDTO recCard = RecommendationCardDTO.builder()
                                .type("RECOMMENDATION")
                                .title("🌟 店内相似推荐")
                                .healthTip("本店暂未提供【" + candidateName + "】，不过为您找到了口感风味极佳的相似招牌！")
                                .items(cardItems)
                                .build();

                        return CustomerCopilotChatResponse.builder()
                                .reply("本店暂未提供【" + candidateName + "】，不过为您推荐了本店好评招牌【" + similarDish.getName() + "】(¥" + similarDish.getPrice() + ")，您可以点击下方卡片尝尝鲜哦~")
                                .intent(CustomerCopilotIntent.RECOMMENDATION_QUERY.name())
                                .recommendationCard(recCard)
                                .suggestionChips(List.of("来一份" + similarDish.getName(), "推荐招牌菜", "呼叫服务员"))
                                .build();
                    }

                    return handleRecommendationQuery("推荐招牌菜", availableDishes, "本店暂未提供【" + candidateName + "】，您可以看看我们的招牌菜~");
                }
            }
        }

        // 11. 多维菜品推荐咨询 (RECOMMENDATION_QUERY)
        // 覆盖：不辣、清淡、微辣、麻辣、酸甜、老人、小孩、健身、减脂、高蛋白、素食、海鲜、饮品、主食、招牌等
        if (msg.contains("推荐") || msg.contains("招牌") || msg.contains("特色") || msg.contains("清淡")
                || msg.contains("不辣") || msg.contains("微辣") || msg.contains("麻辣") || msg.contains("老人")
                || msg.contains("小孩") || msg.contains("儿童") || msg.contains("好吃的") || msg.contains("素食")
                || msg.contains("素菜") || msg.contains("减脂") || msg.contains("低卡") || msg.contains("高蛋白")
                || msg.contains("海鲜") || msg.contains("主食") || msg.contains("面") || msg.contains("饮品")
                || msg.contains("饮料") || msg.contains("甜品") || msg.contains("便宜") || msg.contains("性价比")
                || msg.contains("酸") || msg.contains("辣") || msg.contains("实惠") || msg.contains("划算")
                || msg.contains("人吃") || msg.contains("几人")) {

            return handleRecommendationQuery(msg, availableDishes);
        }

        // 12. 默认引导兜底
        return CustomerCopilotChatResponse.builder()
                .reply("您好！我是您的就餐管家。您可以直接吩咐我选菜配餐、加减购物车份数、呼叫服务员或查看订单出餐进度。请问有什么可以帮您？")
                .intent(CustomerCopilotIntent.RECOMMENDATION_QUERY.name())
                .suggestionChips(List.of("我肚子不舒服怎么吃", "推荐招牌菜", "今天吃什么", "呼叫服务员"))
                .build();
    }

    /**
     * 核心两阶段行动卡片安全计算算法 (Two-Phase Action Card Protocol Math)
     */
    public CopilotActionCardDTO buildCartActionCard(
            Dish dish,
            int delta,
            List<CustomerCartItemDTO> cart,
            String spec) {

        int currentQty = getCartQty(cart, dish.getId());
        int targetQty = Math.max(0, currentQty + delta);
        int effectiveDelta = targetQty - currentQty;
        BigDecimal unitPrice = dish.getPrice() != null ? dish.getPrice() : BigDecimal.ZERO;
        BigDecimal priceDelta = unitPrice.multiply(BigDecimal.valueOf(effectiveDelta));

        boolean needConfirm = effectiveDelta < 0;
        String action = effectiveDelta > 0 ? "CART_ADD" : "CART_UPDATE";
        String confirmText = effectiveDelta < 0
                ? "确认减" + Math.abs(effectiveDelta) + "份"
                : "确认加" + effectiveDelta + "份";

        String prompt = effectiveDelta < 0
                ? "已准备从购物车中减去 " + Math.abs(effectiveDelta) + " 份【" + dish.getName() + "】，修改后剩余 " + targetQty + " 份。"
                : "已为您添加 " + effectiveDelta + " 份【" + dish.getName() + "】至购物车。";

        return CopilotActionCardDTO.builder()
                .type("ACTION_CARD")
                .action(action)
                .cardId("act_" + System.currentTimeMillis() + "_" + dish.getId())
                .dishId(dish.getId())
                .dishName(dish.getName())
                .imageUrl(dish.getImageUrl())
                .unitPrice(unitPrice)
                .currentQty(currentQty)
                .delta(effectiveDelta)
                .targetQty(targetQty)
                .priceDelta(priceDelta)
                .specification(spec)
                .requireConfirm(needConfirm)
                .confirmText(confirmText)
                .cancelText("暂不修改")
                .confirmPrompt(prompt)
                .build();
    }

    public boolean isAutoOrderIntent(String text) {
        if (text == null || text.trim().isEmpty()) return false;
        if (text.contains("怎么下单") || text.contains("如何下单") || text.contains("不下单") || text.contains("未下单")) {
            return false;
        }
        return text.contains("并下单")
                || text.contains("直接下单")
                || text.contains("帮我下单")
                || text.contains("立即下单")
                || text.contains("立刻下单")
                || text.contains("提交点单")
                || text.contains("直接落单")
                || text.contains("帮我落单")
                || text.contains("帮我点单")
                || (text.contains("下单") && !text.contains("订单") && !text.contains("退单") && !text.contains("买单"));
    }

    public List<String> buildActionTrace(String dishName, int delta, boolean isAutoOrder) {
        List<String> trace = new ArrayList<>();
        trace.add("🔍 定位菜品: " + dishName);
        trace.add("🛒 加入购物车: 数量 x" + delta);
        trace.add(isAutoOrder ? "🧾 自动提交点单" : "⏳ 留存购物车待确认");
        return trace;
    }

    private List<String> buildAlternativeSuggestionChips(List<CustomerCartItemDTO> cart, List<Dish> availableDishes) {
        List<String> chips = new ArrayList<>();
        if (cart != null && !cart.isEmpty()) {
            for (CustomerCartItemDTO it : cart) {
                if (it.getName() != null && it.getQuantity() != null && it.getQuantity() > 0 && chips.size() < 2) {
                    chips.add("减1份" + it.getName());
                }
            }
        }
        if (chips.isEmpty() && availableDishes != null && !availableDishes.isEmpty()) {
            chips.add("推荐招牌菜");
            chips.add("来一份" + availableDishes.get(0).getName());
        } else {
            chips.add("推荐招牌菜");
        }
        chips.add("查看购物车");
        chips.add("呼叫服务员");
        return chips.stream().distinct().limit(4).toList();
    }

    private String extractCandidateDishName(String text) {
        if (text == null || text.trim().isEmpty()) return null;
        Pattern p = Pattern.compile("(?:减|少|不要|退|撤|取消|加|添|来|要|点|吃)\\s*(?:[+-]?\\d+|[一二两三四五六七八九十]+)?\\s*(?:份|个|碗|盘|听|瓶|杯)?\\s*([\\u4e00-\\u9fa5a-zA-Z0-9]{2,10})");
        Matcher m = p.matcher(text);
        if (m.find()) {
            String candidate = m.group(1).trim();
            candidate = candidate.replaceAll("^(一份|两个|这个|那个|我的|当前|帮我|麻烦|的)+", "");
            if (candidate.length() >= 2) {
                return candidate;
            }
        }
        return null;
    }

    private CustomerCartItemDTO findCartItemByName(String name, List<CustomerCartItemDTO> cart) {
        if (name == null || cart == null) return null;
        for (CustomerCartItemDTO it : cart) {
            if (it.getName() != null && (name.contains(it.getName()) || it.getName().contains(name))) {
                return it;
            }
        }
        return null;
    }

    private int getCartQty(List<CustomerCartItemDTO> cart, Long dishId) {
        if (cart == null || dishId == null) return 0;
        return cart.stream()
                .filter(i -> dishId.equals(i.getDishId()))
                .mapToInt(i -> i.getQuantity() != null ? i.getQuantity() : 0)
                .sum();
    }

    private static final Pattern ACTION_QUANTITY_PATTERN = Pattern.compile("(?:减|少|加|添|退|来|撤|要|点)\\s*([+-]?\\d+|[一二两三四五六七八九十]+)\\s*(?:份|个|碗|盘|听|瓶|杯)?");
    private static final Pattern QUANTITY_DELTA_PATTERN = Pattern.compile("([+-]?\\d+)\\s*(?:份|个|碗|盘|听|瓶|杯)");
    private static final Pattern CHINESE_NUMBER_PATTERN = Pattern.compile("(一|两|二|三|四|五|六|七|八|九|十)\\s*(?:份|个|碗|盘|听|瓶|杯)");

    private int parseQuantityDelta(String text) {
        boolean isNegative = text.contains("减") || text.contains("少") || text.contains("不要") || text.contains("退") || text.contains("-");
        int qty = parseQuantity(text, 1);
        return isNegative ? -qty : qty;
    }

    private int parseQuantity(String text, int defaultVal) {
        // 1. 优先匹配具有加减行动动词的数字："减5份", "来2碗", "加3个"
        Matcher actionMatcher = ACTION_QUANTITY_PATTERN.matcher(text);
        if (actionMatcher.find()) {
            String val = actionMatcher.group(1);
            Integer parsed = parseNumberString(val);
            if (parsed != null) return parsed;
        }

        // 2. 带有具体菜品量词的数字："5份", "2碗"
        Matcher m = QUANTITY_DELTA_PATTERN.matcher(text);
        if (m.find()) {
            try {
                return Math.abs(Integer.parseInt(m.group(1)));
            } catch (Exception ignored) {}
        }
        Matcher cm = CHINESE_NUMBER_PATTERN.matcher(text);
        if (cm.find()) {
            Integer parsed = parseNumberString(cm.group(1));
            if (parsed != null) return parsed;
        }

        return defaultVal;
    }

    private Integer parseNumberString(String str) {
        if (str == null) return null;
        try {
            return Math.abs(Integer.parseInt(str));
        } catch (NumberFormatException ignored) {}
        return switch (str) {
            case "一" -> 1;
            case "两", "二" -> 2;
            case "三" -> 3;
            case "四" -> 4;
            case "五" -> 5;
            case "六" -> 6;
            case "七" -> 7;
            case "八" -> 8;
            case "九" -> 9;
            case "十" -> 10;
            default -> null;
        };
    }

    private Dish matchDishFromText(String text, List<Dish> dishes, List<CustomerCartItemDTO> cart) {
        if (dishes == null) return null;
        if (cart != null) {
            List<CustomerCartItemDTO> sortedCart = cart.stream()
                    .filter(i -> i.getName() != null)
                    .sorted((a, b) -> Integer.compare(b.getName().length(), a.getName().length()))
                    .toList();
            for (CustomerCartItemDTO item : sortedCart) {
                if (text.contains(item.getName())) {
                    return findDishById(item.getDishId(), dishes);
                }
                String clean = item.getName().replaceAll("^(精品|招牌|特色|炭烤|秘制|清炒|农家|正宗|经典)", "");
                if (clean.length() >= 2 && text.contains(clean)) {
                    return findDishById(item.getDishId(), dishes);
                }
            }
        }
        List<Dish> sortedDishes = dishes.stream()
                .filter(d -> d.getName() != null)
                .sorted((a, b) -> Integer.compare(b.getName().length(), a.getName().length()))
                .toList();
        for (Dish d : sortedDishes) {
            if (text.contains(d.getName())) {
                return d;
            }
            String clean = d.getName().replaceAll("^(精品|招牌|特色|炭烤|秘制|清炒|农家|正宗|经典)", "");
            if (clean.length() >= 2 && text.contains(clean)) {
                return d;
            }
        }
        return null;
    }

    private Dish findDishByName(String name, List<Dish> dishes) {
        if (name == null || dishes == null) return null;
        // 1. 优先全字精确匹配（区分米饭与黄焖鸡米饭）
        for (Dish d : dishes) {
            if (d.getName() != null && name.equalsIgnoreCase(d.getName().trim())) {
                return d;
            }
        }
        // 2. 其次去除常见前缀后精确匹配（如“精品五花肉”对应“五花肉”）
        for (Dish d : dishes) {
            if (d.getName() != null) {
                String clean = d.getName().replaceAll("^(精品|招牌|特色|炭烤|秘制|清炒|农家|正宗|经典)", "");
                if (name.equalsIgnoreCase(clean.trim())) {
                    return d;
                }
            }
        }
        // 3. 次选包含匹配（优先更短、更贴近的菜品名称）
        Dish candidate = null;
        for (Dish d : dishes) {
            if (d.getName() != null && d.getName().contains(name)) {
                if (candidate == null || d.getName().length() < candidate.getName().length()) {
                    candidate = d;
                }
            }
        }
        return candidate;
    }

    private Dish findDishById(Long id, List<Dish> dishes) {
        if (id == null || dishes == null) return null;
        return dishes.stream().filter(d -> id.equals(d.getId())).findFirst().orElse(null);
    }

    private boolean isColdDrink(Dish dish) {
        if (dish == null) return false;
        String name = dish.getName() != null ? dish.getName() : "";
        String cat = dish.getCategory() != null ? dish.getCategory() : "";
        return name.contains("可乐") || name.contains("雪碧") || name.contains("果汁")
                || name.contains("奶茶") || name.contains("茶") || cat.contains("饮料") || cat.contains("酒水") || cat.contains("冷饮");
    }

    private CustomerCopilotChatResponse checkAmbiguousDishChoice(String msg, List<Dish> availableDishes) {
        if (availableDishes == null || availableDishes.isEmpty()) return null;
        boolean wantsOrder = msg.contains("来") || msg.contains("要") || msg.contains("点") || msg.contains("吃") || msg.contains("一份") || msg.contains("个");
        if (!wantsOrder) return null;

        List<String> keywords = List.of("鸡", "鱼", "牛肉", "排骨", "面", "饭", "沙拉", "粥");
        for (String kw : keywords) {
            // 如果用户消息简短且包含粗粒度关键词，但未精确匹配任一单品
            if (msg.contains(kw) && msg.length() <= 8) {
                // 检查是否已有完全匹配的单品
                boolean exactMatch = availableDishes.stream()
                        .anyMatch(d -> d.getName() != null && msg.contains(d.getName()));
                if (exactMatch) continue;

                List<Dish> matches = availableDishes.stream()
                        .filter(d -> d.getName() != null && d.getName().contains(kw))
                        .limit(3)
                        .toList();

                if (matches.size() >= 2) {
                    List<String> names = matches.stream().map(Dish::getName).toList();
                    ClarificationContextDTO ctx = ClarificationContextDTO.builder()
                            .originalQuery(msg)
                            .pendingIntent(CustomerCopilotIntent.CART_MUTATION.name())
                            .missingSlot("DISH_CHOICE")
                            .candidateQuantity(parseQuantity(msg, 1))
                            .build();

                    return CustomerCopilotChatResponse.builder()
                            .reply("为您在菜单中找到多道【" + kw + "】相关菜品：" + String.join("、", names) + "，请问您想点哪一道呢？")
                            .intent(CustomerCopilotIntent.CLARIFICATION_NEEDED.name())
                            .clarificationOptions(names)
                            .clarificationContext(ctx)
                            .suggestionChips(names)
                            .build();
                }
            }
        }
        return null;
    }

    private List<Dish> filterDishesByQuery(String msg, List<Dish> dishes) {
        if (dishes == null || dishes.isEmpty()) return Collections.emptyList();

        boolean hasSour = msg.contains("酸");
        boolean hasSpicy = msg.contains("辣") && !msg.contains("不辣");
        boolean hasMildNoSpicy = msg.contains("不辣") || msg.contains("清淡");
        boolean hasAffordable = msg.contains("实惠") || msg.contains("便宜") || msg.contains("划算") || msg.contains("性价比");
        boolean hasElderChild = msg.contains("老人") || msg.contains("小孩") || msg.contains("儿童");
        boolean hasDiet = msg.contains("减脂") || msg.contains("低卡");
        boolean hasHighProtein = msg.contains("高蛋白") || msg.contains("健身");
        boolean hasVegetarian = msg.contains("素食") || msg.contains("素菜");
        boolean hasDrinks = msg.contains("饮品") || msg.contains("饮料") || msg.contains("喝") || msg.contains("水");
        boolean hasDessert = msg.contains("甜品") || msg.contains("甜点");
        boolean hasStaple = msg.contains("主食") || msg.contains("面") || msg.contains("饭");

        // 如果用户有特定复合标签/风味需求，使用综合打分法排序
        if (hasSour || hasSpicy || hasMildNoSpicy || hasAffordable || hasElderChild || hasDiet || hasHighProtein || hasVegetarian || hasDrinks || hasDessert || hasStaple) {
            class ScoredDish {
                final Dish dish;
                final int score;
                ScoredDish(Dish dish, int score) { this.dish = dish; this.score = score; }
            }
            List<ScoredDish> scored = new ArrayList<>();
            for (Dish d : dishes) {
                int s = 0;
                String taste = d.getTaste() != null ? d.getTaste() : "";
                String name = d.getName() != null ? d.getName() : "";
                String cat = d.getCategory() != null ? d.getCategory() : "";
                BigDecimal price = d.getPrice() != null ? d.getPrice() : BigDecimal.valueOf(999);

                if (hasSour) {
                    if (taste.contains("酸") || name.contains("酸") || taste.contains("醋")) s += 15;
                }
                if (hasSpicy) {
                    if (taste.contains("辣") || name.contains("辣") || cat.contains("川湘")) {
                        s += 15;
                        if (msg.contains("微辣") && taste.contains("微辣")) s += 5;
                        if ((msg.contains("麻辣") || msg.contains("香辣")) && (taste.contains("麻辣") || taste.contains("香辣"))) s += 5;
                    }
                }
                if (hasMildNoSpicy) {
                    if (!taste.contains("辣") && !name.contains("辣") && (taste.contains("清淡") || taste.contains("原味") || taste.contains("酸甜"))) s += 15;
                }
                if (hasAffordable) {
                    if (price.compareTo(BigDecimal.valueOf(25)) <= 0) s += 12;
                    else if (price.compareTo(BigDecimal.valueOf(35)) <= 0) s += 6;
                }
                if (hasElderChild) {
                    if ((d.getSuitablePeople() != null && (d.getSuitablePeople().contains("儿童") || d.getSuitablePeople().contains("老人") || d.getSuitablePeople().contains("家庭")))
                            || cat.contains("儿童")) s += 15;
                }
                if (hasDiet) {
                    if (cat.contains("减脂") || (d.getCalories() != null && d.getCalories() <= 350)) s += 15;
                }
                if (hasHighProtein) {
                    if (cat.contains("高蛋白") || (d.getProtein() != null && d.getProtein().doubleValue() >= 30.0)) s += 15;
                }
                if (hasVegetarian) {
                    if (cat.contains("素") || name.contains("时蔬") || name.contains("西兰花") || name.contains("豆腐")) s += 15;
                }
                if (hasDrinks && (cat.contains("饮品") || cat.contains("饮料") || cat.contains("冷饮"))) s += 15;
                if (hasDessert && cat.contains("甜品")) s += 15;
                if (hasStaple && (cat.contains("面") || cat.contains("米饭"))) s += 15;

                // 销量热度微弱加权
                if (d.getSales() != null && d.getSales() > 0) {
                    s += Math.min(d.getSales(), 5);
                }

                if (s > 0) {
                    scored.add(new ScoredDish(d, s));
                }
            }

            if (!scored.isEmpty()) {
                scored.sort((a, b) -> {
                    int c = Integer.compare(b.score, a.score);
                    if (c != 0) return c;
                    return (a.dish.getPrice() != null && b.dish.getPrice() != null)
                            ? a.dish.getPrice().compareTo(b.dish.getPrice()) : 0;
                });
                return scored.stream().map(sd -> sd.dish).toList();
            }
        }

        // 默认按销量排行推荐热门畅销菜品
        return dishes.stream()
                .sorted((a, b) -> Integer.compare(b.getSales() != null ? b.getSales() : 0, a.getSales() != null ? a.getSales() : 0))
                .toList();
    }

    private String describeRecommendationDimension(String msg) {
        if (msg.contains("酸") && msg.contains("辣")) {
            if (msg.contains("实惠") || msg.contains("便宜") || msg.contains("性价比")) return "【酸辣开胃·实惠精选】";
            return "【酸辣开胃】";
        }
        if (msg.contains("实惠") || msg.contains("便宜") || msg.contains("性价比") || msg.contains("划算")) return "【实惠高性价比】";
        if (msg.contains("不辣") || msg.contains("清淡")) return "【清淡不辣】";
        if (msg.contains("微辣")) return "【微辣鲜香】";
        if (msg.contains("麻辣") || msg.contains("重口味")) return "【川湘麻辣】";
        if (msg.contains("老人") || msg.contains("小孩") || msg.contains("儿童")) return "【老少皆宜·营养亲子】";
        if (msg.contains("减脂") || msg.contains("低卡")) return "【低卡减脂轻食】";
        if (msg.contains("高蛋白")) return "【高蛋白健身优选】";
        if (msg.contains("素食") || msg.contains("素菜")) return "【健康素食】";
        if (msg.contains("饮品") || msg.contains("饮料")) return "【清爽解渴饮品】";
        if (msg.contains("甜品")) return "【美味餐后甜品】";
        if (msg.contains("主食") || msg.contains("面") || msg.contains("饭")) return "【饱腹暖胃主食】";
        return "【热评口碑招牌】";
    }

    private CustomerCopilotChatResponse handleRecommendationQuery(String msg, List<Dish> availableDishes) {
        return handleRecommendationQuery(msg, availableDishes, null);
    }

    private CustomerCopilotChatResponse handleRecommendationQuery(String msg, List<Dish> availableDishes, String replyPrefix) {
        if (availableDishes == null || availableDishes.isEmpty()) {
            return CustomerCopilotChatResponse.builder()
                    .reply("本店菜单正在准备中，请稍后刷新查看~")
                    .intent(CustomerCopilotIntent.RECOMMENDATION_QUERY.name())
                    .suggestionChips(List.of("呼叫服务员"))
                    .build();
        }

        List<Dish> filtered = filterDishesByQuery(msg, availableDishes);
        List<String> recs = new ArrayList<>();
        List<RecommendationCardDTO.Item> cardItems = new ArrayList<>();
        for (Dish d : filtered) {
            if (recs.size() < 3) {
                recs.add("【" + d.getName() + "】(¥" + d.getPrice() + ")");
                cardItems.add(RecommendationCardDTO.Item.builder()
                        .dishId(d.getId())
                        .name(d.getName())
                        .price(d.getPrice() != null ? d.getPrice() : BigDecimal.ZERO)
                        .imageUrl(d.getImageUrl() != null ? d.getImageUrl() : "")
                        .tag(d.getTaste() != null ? d.getTaste() : (d.getCategory() != null ? d.getCategory() : "精选"))
                        .reason(d.getDescription() != null && !d.getDescription().isEmpty() ? d.getDescription() : "主厨精选风味")
                        .build());
            }
        }
        String topRec = !filtered.isEmpty() ? filtered.get(0).getName() : "招牌菜";
        String dimensionDesc = describeRecommendationDimension(msg);

        RecommendationCardDTO recCard = RecommendationCardDTO.builder()
                .type("RECOMMENDATION")
                .title("🌟 " + dimensionDesc.replace("【", "").replace("】", "") + "推荐")
                .healthTip("为您精选本店好评菜品，点击卡片即可直接加入购物车。")
                .items(cardItems)
                .build();

        String prefix = (replyPrefix != null && !replyPrefix.isEmpty())
                ? replyPrefix
                : "为您精选" + dimensionDesc + "推荐：";

        String finalReply;
        if (prefix.contains("~")) {
            finalReply = prefix;
        } else {
            finalReply = prefix + String.join("、", recs) + "。您可以直接告诉我“来一份" + topRec + "”或点击卡片加入购物车哦~";
        }

        return CustomerCopilotChatResponse.builder()
                .reply(finalReply)
                .intent(CustomerCopilotIntent.RECOMMENDATION_QUERY.name())
                .recommendationCard(recCard)
                .suggestionChips(filtered.stream().limit(3).map(d -> "来一份" + d.getName()).toList())
                .build();
    }

    CustomerCopilotChatResponse tryLlmAnalyze(CustomerCopilotChatRequest request, List<Dish> dishes) {
        return tryLlmAnalyze(request, dishes, Collections.emptyList());
    }

    CustomerCopilotChatResponse tryLlmAnalyze(CustomerCopilotChatRequest request, List<Dish> dishes, List<WaiterOrderDTO> activeOrders) {
        if (aiModelConfig == null || httpClient == null) return null;
        var config = aiModelConfig.getParse();
        if (config == null || config.getApiKey() == null || config.getApiKey().trim().isEmpty() || config.getApiKey().contains("placeholder")) {
            config = aiModelConfig.getScript();
        }
        if (config == null || config.getApiKey() == null || config.getApiKey().trim().isEmpty() || config.getApiKey().contains("placeholder")) {
            return null;
        }

        try {
            // 轻量快速模型尝试解析结构化意图（超时保护 1200ms）
            StringBuilder systemPrompt = new StringBuilder();
            systemPrompt.append("You are an intelligent restaurant customer copilot. Extract user intent into JSON: ")
                    .append("{\"intent\":\"CART_MUTATION|CART_QUERY|RECOMMENDATION_QUERY|DISH_INQUIRY|ORDER_STATUS_QUERY|CHECKOUT_QUERY|SERVICE_ASSISTANCE|REVIEW_FEEDBACK|CLARIFICATION_NEEDED|OUT_OF_SCOPE_FALLBACK|HEALTH_DIETARY_ADVISORY\",")
                    .append("\"reply\":\"chinese reply\",\"candidateDish\":\"dish name\",\"delta\":0,\"missingSlot\":\"TEMPERATURE|SPICE_LEVEL|DISH_CHOICE\"}. ");
            systemPrompt.append("RULES: 1. If user describes tastes/preferences (e.g. 辣一点, 酸一点, 清淡, 实惠, 便宜), party size (e.g. 三个人吃), or asks for dish suggestions/combinations, intent MUST be RECOMMENDATION_QUERY, NEVER CART_MUTATION. ");
            systemPrompt.append("2. Only set CART_MUTATION if the user explicitly specifies a concrete single dish name from the store menu to add/remove. ");
            if (dishes != null && !dishes.isEmpty()) {
                systemPrompt.append("Store menu: ");
                int menuLimit = Math.min(dishes.size(), 30);
                for (int i = 0; i < menuLimit; i++) {
                    Dish d = dishes.get(i);
                    systemPrompt.append(d.getName()).append("(").append(d.getTaste() != null ? d.getTaste() : "").append(",¥").append(d.getPrice()).append(")");
                    if (i < menuLimit - 1) systemPrompt.append(", ");
                }
                systemPrompt.append(". ");
            }

            Map<String, Object> body = new HashMap<>();
            body.put("model", config.getModel());
            body.put("messages", List.of(
                    Map.of("role", "system", "content", systemPrompt.toString()),
                    Map.of("role", "user", "content", request.getMessage())
            ));
            body.put("max_tokens", 300);
            body.put("temperature", 0.2);
            body.put("response_format", Map.of("type", "json_object"));

            Request okReq = new Request.Builder()
                    .url(config.getBaseUrl() + "/chat/completions")
                    .addHeader("Authorization", "Bearer " + config.getApiKey())
                    .addHeader("Content-Type", "application/json")
                    .post(RequestBody.create(objectMapper.writeValueAsString(body), MediaType.parse("application/json")))
                    .build();

            try (Response response = httpClient.newCall(okReq).execute()) {
                if (response.isSuccessful() && response.body() != null) {
                    JsonNode root = objectMapper.readTree(response.body().string());
                    JsonNode choices = root.path("choices");
                    if (choices.isArray() && choices.size() > 0) {
                        String content = choices.get(0).path("message").path("content").asText();
                        if (!content.isEmpty()) {
                            JsonNode json = objectMapper.readTree(content);
                            String intent = json.path("intent").asText();
                            String reply = json.path("reply").asText();
                            String candidateDish = json.has("candidateDish") && !json.path("candidateDish").isNull() ? json.path("candidateDish").asText() : null;
                            int delta = json.has("delta") && !json.path("delta").isNull() ? json.path("delta").asInt(0) : 0;

                            if (intent != null && !intent.isEmpty() && reply != null && !reply.isEmpty()) {
                                log.info("[CustomerCopilot-LLM] Resolved intent={}, reply={}, candidateDish={}, delta={}",
                                        intent, reply, candidateDish, delta);

                                if ("HEALTH_DIETARY_ADVISORY".equalsIgnoreCase(intent)) {
                                    CustomerCopilotChatResponse healthResp = checkHealthDietaryAdvisory(request.getMessage(), dishes);
                                    if (healthResp != null) {
                                        return healthResp;
                                    }
                                }

                                String msg = request.getMessage();
                                boolean hasPreferenceCue = msg.contains("辣") || msg.contains("酸")
                                        || msg.contains("实惠") || msg.contains("便宜") || msg.contains("划算")
                                        || msg.contains("人吃") || msg.contains("推荐") || msg.contains("清淡")
                                        || msg.contains("特色") || msg.contains("吃什么") || msg.contains("点什么");

                                boolean isMultiOrDesc = candidateDish != null && (candidateDish.contains(",") || candidateDish.contains("，")
                                        || candidateDish.contains("、") || candidateDish.contains("一点") || candidateDish.contains("实惠"));

                                boolean matchesExactDish = false;
                                if (candidateDish != null && !isMultiOrDesc) {
                                    matchesExactDish = findDishByName(candidateDish.trim(), dishes) != null
                                            || matchDishFromText(candidateDish.trim(), dishes, request.getCart()) != null;
                                }

                                if ("CART_MUTATION".equalsIgnoreCase(intent) && (!matchesExactDish || isMultiOrDesc) && hasPreferenceCue) {
                                    log.info("[CustomerCopilot-LLM] Overriding false CART_MUTATION to RECOMMENDATION_QUERY for: '{}'", msg);
                                    intent = "RECOMMENDATION_QUERY";
                                }

                                if ("RECOMMENDATION_QUERY".equalsIgnoreCase(intent)) {
                                    CustomerCopilotChatResponse comboResp = handleRecommendationQuery(request.getMessage(), dishes);
                                    if (comboResp != null) {
                                        return comboResp;
                                    }
                                }

                                CustomerCopilotChatResponse actionResp = buildLlmActionResponse(
                                        intent, reply, candidateDish, delta, request, dishes, activeOrders);
                                if (actionResp != null) {
                                    return actionResp;
                                }

                                boolean hasMutationKeyword = request.getMessage().contains("减")
                                        || request.getMessage().contains("少")
                                        || request.getMessage().contains("加")
                                        || request.getMessage().contains("添")
                                        || request.getMessage().contains("退")
                                        || request.getMessage().contains("撤")
                                        || request.getMessage().contains("不要")
                                        || request.getMessage().contains("清空");
                                if ("CART_MUTATION".equalsIgnoreCase(intent) || hasMutationKeyword) {
                                    log.info("[CustomerCopilot-LLM] Unconfirmed mutation, falling back to deterministic rules for: '{}'", request.getMessage());
                                    return null;
                                }

                                if ("RECOMMENDATION_QUERY".equalsIgnoreCase(intent)) {
                                    CustomerCopilotChatResponse comboResp = handleGeneralDiningConsultation(request.getMessage(), dishes);
                                    if (comboResp != null) {
                                        return comboResp;
                                    }
                                }

                                return CustomerCopilotChatResponse.builder()
                                        .intent(intent)
                                        .reply(reply)
                                        .suggestionChips(List.of("推荐招牌菜", "我肚子不舒服怎么吃", "呼叫服务员"))
                                        .build();
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            log.debug("[CustomerCopilot-LLM] Fallback to deterministic rules: {}", e.getMessage());
        }
        return null;
    }

    CustomerCopilotChatResponse buildLlmActionResponse(
            String intent,
            String reply,
            String candidateDish,
            int delta,
            CustomerCopilotChatRequest request,
            List<Dish> dishes,
            List<WaiterOrderDTO> activeOrders) {

        if (!"CART_MUTATION".equalsIgnoreCase(intent)) {
            return null;
        }

        if (candidateDish == null || candidateDish.trim().isEmpty()) {
            candidateDish = extractCandidateDishName(request.getMessage());
        }

        if (candidateDish == null || candidateDish.trim().isEmpty()) {
            return null;
        }

        String trimmedDish = candidateDish.trim();
        if (delta == 0) {
            delta = parseQuantityDelta(request.getMessage());
        }

        if (delta < 0) {
            // 1. 检查 activeOrders -> DISH_RETURN_REQUEST 卡片
            if (activeOrders != null) {
                for (WaiterOrderDTO o : activeOrders) {
                    if ("COMPLETED".equalsIgnoreCase(o.getStatus()) || "CANCELLED".equalsIgnoreCase(o.getStatus())) continue;
                    if (o.getItems() != null) {
                        for (CustomerOrderItemDTO item : o.getItems()) {
                            if (item.getName() != null && (item.getName().contains(trimmedDish) || trimmedDish.contains(item.getName()))) {
                                int returnQty = Math.min(item.getQuantity() != null ? item.getQuantity() : 1, Math.abs(delta));
                                if (returnQty <= 0) returnQty = 1;
                                BigDecimal price = item.getPrice() != null ? item.getPrice() : BigDecimal.ZERO;
                                BigDecimal refund = price.multiply(BigDecimal.valueOf(returnQty));
                                String orderDesc = "PENDING".equalsIgnoreCase(o.getStatus()) ? "后厨待备菜" :
                                        ("CONFIRMED".equalsIgnoreCase(o.getStatus()) ? "后厨制作中" : "已上菜就餐中");

                                CopilotActionCardDTO card = CopilotActionCardDTO.builder()
                                        .type("ACTION_CARD")
                                        .action("DISH_RETURN_REQUEST")
                                        .cardId("ret_" + System.currentTimeMillis() + "_" + o.getId() + "_" + item.getDishId())
                                        .dishId(item.getDishId())
                                        .dishName(item.getName())
                                        .orderId(o.getId())
                                        .orderStatus(o.getStatus())
                                        .orderStatusDesc(orderDesc)
                                        .currentQty(item.getQuantity())
                                        .delta(-returnQty)
                                        .targetQty(Math.max(0, (item.getQuantity() != null ? item.getQuantity() : 1) - returnQty))
                                        .unitPrice(price)
                                        .refundAmount(refund)
                                        .requireConfirm(true)
                                        .confirmText("向服务员申请退菜")
                                        .cancelText("暂不退菜")
                                        .confirmPrompt("该菜品已属于已提交批次（订单 #" + o.getId() + "），需服务员向后厨核实并审批。")
                                        .reason("顾客通过AI专属管家申请退菜")
                                        .build();

                                return CustomerCopilotChatResponse.builder()
                                        .reply("【" + item.getName() + "】已处于 " + orderDesc + " 阶段，无法直接从购物车中移除。已为您生成退菜申请卡片，点击确认后将即刻通知负责服务员：")
                                        .intent(CustomerCopilotIntent.SUBMITTED_ORDER_GUARD.name())
                                        .actionCard(card)
                                        .suggestionChips(List.of("向服务员申请退菜", "暂不退菜"))
                                        .build();
                            }
                        }
                    }
                }
            }

            // 2. 检查 cart
            CustomerCartItemDTO cartItem = findCartItemByName(trimmedDish, request.getCart());
            if (cartItem != null && cartItem.getQuantity() != null && cartItem.getQuantity() > 0) {
                Dish dish = findDishById(cartItem.getDishId(), dishes);
                if (dish == null) dish = findDishByName(trimmedDish, dishes);
                if (dish == null) {
                    dish = new Dish();
                    dish.setId(cartItem.getDishId());
                    dish.setName(cartItem.getName());
                    dish.setPrice(cartItem.getPrice());
                }
                CopilotActionCardDTO card = buildCartActionCard(dish, delta, request.getCart(), "标准");
                String responseReply = "已为您找到购物车中的【" + dish.getName() + "】，准备为您减去 " + Math.abs(card.getDelta()) + " 份，请确认：";
                return CustomerCopilotChatResponse.builder()
                        .intent(CustomerCopilotIntent.CART_MUTATION.name())
                        .reply(responseReply)
                        .actionCard(card)
                        .suggestionChips(List.of(card.getConfirmText(), "暂不修改"))
                        .build();
            } else {
                // 购物车中暂无该菜品
                return CustomerCopilotChatResponse.builder()
                        .reply("您当前暂未点选【" + trimmedDish + "】，请确认菜品名称~")
                        .intent(CustomerCopilotIntent.CART_MUTATION.name())
                        .actionCard(null)
                        .suggestionChips(buildAlternativeSuggestionChips(request.getCart(), dishes))
                        .build();
            }
        } else {
            // delta > 0: 添加菜品
            Dish dish = findDishByName(trimmedDish, dishes);
            if (dish == null) {
                dish = matchDishFromText(trimmedDish, dishes, request.getCart());
            }
            if (dish != null) {
                int addQty = delta > 0 ? delta : 1;
                boolean isAutoOrder = isAutoOrderIntent(request.getMessage());
                CopilotActionCardDTO card = buildCartActionCard(dish, addQty, request.getCart(), "标准");
                if (isAutoOrder) {
                    card.setAutoSubmit(true);
                    card.setAction("CART_ADD_AND_SUBMIT");
                    card.setConfirmText("确认点单并提交");
                    card.setConfirmPrompt("已为您添加 " + card.getDelta() + " 份【" + dish.getName() + "】并自动提交点单。");
                } else {
                    card.setAutoSubmit(false);
                }
                List<String> actionTrace = buildActionTrace(dish.getName(), card.getDelta(), isAutoOrder);
                String responseReply = isAutoOrder
                        ? "已为您添加 " + card.getDelta() + " 份【" + dish.getName() + "】并提交点单~"
                        : "已为您添加 " + card.getDelta() + " 份【" + dish.getName() + "】至购物车~";
                return CustomerCopilotChatResponse.builder()
                        .intent(CustomerCopilotIntent.CART_MUTATION.name())
                        .reply(responseReply)
                        .actionCard(card)
                        .actionTrace(actionTrace)
                        .suggestionChips(isAutoOrder ? List.of("查看订单进度", "呼叫服务员", "我要加水") : List.of("查看购物车", "推荐其他菜", "呼叫服务员"))
                        .build();
            } else {
                boolean isMultiDishOrDesc = trimmedDish.contains(",") || trimmedDish.contains("，") || trimmedDish.contains("、")
                        || trimmedDish.contains("一点") || trimmedDish.contains("实惠") || trimmedDish.contains("便宜") || trimmedDish.contains("人吃");
                if (isMultiDishOrDesc || request.getMessage().contains("推荐") || request.getMessage().contains("吃什么") || request.getMessage().contains("点什么")) {
                    return handleRecommendationQuery(request.getMessage(), dishes);
                }

                // 若用户点的是单菜单品（如“红烧肉”），先尝试模糊/同系菜品匹配（如店内有“红烧排骨”）
                Dish similarDish = null;
                if (dishes != null) {
                    for (Dish d : dishes) {
                        if (d.getName() == null) continue;
                        if (trimmedDish.length() >= 2 && d.getName().contains(trimmedDish.substring(0, 2))) {
                            similarDish = d;
                            break;
                        }
                    }
                }

                if (similarDish != null) {
                    List<RecommendationCardDTO.Item> cardItems = List.of(
                            RecommendationCardDTO.Item.builder()
                                    .dishId(similarDish.getId())
                                    .name(similarDish.getName())
                                    .price(similarDish.getPrice() != null ? similarDish.getPrice() : BigDecimal.ZERO)
                                    .imageUrl(similarDish.getImageUrl() != null ? similarDish.getImageUrl() : "")
                                    .tag(similarDish.getTaste() != null ? similarDish.getTaste() : "招牌")
                                    .reason(similarDish.getDescription() != null && !similarDish.getDescription().isEmpty() ? similarDish.getDescription() : "主厨精选美味")
                                    .build()
                    );
                    RecommendationCardDTO recCard = RecommendationCardDTO.builder()
                            .type("RECOMMENDATION")
                            .title("🌟 店内相似推荐")
                            .healthTip("本店暂未提供【" + trimmedDish + "】，不过为您找到了口感风味极佳的相似招牌！")
                            .items(cardItems)
                            .build();

                    return CustomerCopilotChatResponse.builder()
                            .reply("本店暂未提供【" + trimmedDish + "】，不过为您推荐了本店好评招牌【" + similarDish.getName() + "】(¥" + similarDish.getPrice() + ")，您可以点击下方卡片尝尝鲜哦~")
                            .intent(CustomerCopilotIntent.RECOMMENDATION_QUERY.name())
                            .recommendationCard(recCard)
                            .suggestionChips(List.of("来一份" + similarDish.getName(), "推荐招牌菜", "呼叫服务员"))
                            .build();
                }

                return handleRecommendationQuery("推荐招牌菜", dishes, "本店暂未提供【" + trimmedDish + "】，您可以看看我们的招牌菜~");
            }
        }
    }

    /**
     * 识别店内物理服务与桌面协助需求 (SERVICE_ASSISTANCE)
     * 支持："帮我倒水", "加水", "拿纸巾", "拿筷子", "呼叫服务员", "打包" 等
     */
    private CustomerCopilotChatResponse checkServiceAssistance(CustomerCopilotChatRequest request, String msg) {
        if (msg == null || msg.trim().isEmpty()) return null;

        boolean isWifi = msg.contains("wifi") || msg.contains("WiFi") || msg.contains("密码");
        boolean isWater = (msg.contains("倒水") || msg.contains("加水") || msg.contains("添水") || msg.contains("倒茶")
                || msg.contains("添茶") || msg.contains("斟水") || msg.contains("来杯水") || msg.contains("要水")
                || msg.contains("喝水") || msg.contains("给点水") || msg.contains("帮我倒水")
                || (msg.contains("水") && (msg.contains("加") || msg.contains("倒") || msg.contains("要") || msg.contains("来") || msg.length() <= 3)))
                && !msg.contains("水煮") && !msg.contains("水果") && !msg.contains("水饺") && !msg.contains("糖水");
        boolean isTissue = msg.contains("纸巾") || msg.contains("餐巾纸") || msg.contains("抽纸") || msg.contains("卫生纸");
        boolean isTableware = msg.contains("筷子") || msg.contains("勺子") || msg.contains("餐具")
                || (msg.contains("碗") && !msg.contains("一碗") && !msg.contains("两碗") && !msg.contains("小碗菜"));
        boolean isPackaging = msg.contains("打包") || msg.contains("餐盒") || msg.contains("打包盒") || msg.contains("打包袋");
        boolean isWaiter = msg.contains("服务员") || msg.contains("呼叫") || msg.contains("叫人") || msg.contains("人工服务");

        if (!isWifi && !isWater && !isTissue && !isTableware && !isPackaging && !isWaiter) {
            return null;
        }

        if (isWifi) {
            return CustomerCopilotChatResponse.builder()
                    .reply("本店无线网络账号为：**ZhiWei_Guest**，密码为：**zhiwei8888**。已同时为您通知服务员，请稍候~")
                    .intent(CustomerCopilotIntent.SERVICE_ASSISTANCE.name())
                    .suggestionChips(List.of("加水", "拿餐具", "要纸巾", "买单"))
                    .build();
        }

        String serviceType;
        String icon;
        String selfServiceTip;
        String reply;

        if (isWater) {
            serviceType = "倒水服务";
            icon = "🚰";
            selfServiceTip = "茶水自助区位于调料台右侧，可免费自取";
            reply = "收到！已通知值班服务员前往您所在的桌位为您斟水，请稍候~";
        } else if (isTissue) {
            serviceType = "纸巾服务";
            icon = "🧻";
            selfServiceTip = "调料台与收银处配有免费纸巾自取点";
            reply = "收到！已通知值班服务员为您送来餐巾纸，请稍候~";
        } else if (isTableware) {
            serviceType = "餐具服务";
            icon = "🥢";
            selfServiceTip = "大厅两侧立柜备有高温消毒备用碗筷";
            reply = "收到！已通知值班服务员为您增添餐具（筷子/小碗），请稍候~";
        } else if (isPackaging) {
            serviceType = "打包服务";
            icon = "🥡";
            selfServiceTip = "本店提供可降解环保餐盒与保温手提袋";
            reply = "收到打包需求！已通知值班服务员为您送来环保打包盒与手提餐袋，请稍候~";
        } else {
            serviceType = "呼叫服务员";
            icon = "🔔";
            selfServiceTip = "服务员正赶往您的桌位，如遇紧急需求可示意大厅巡台值班经理";
            String t = request.getTableNumber() != null && !request.getTableNumber().trim().isEmpty() ? request.getTableNumber() : "当前";
            reply = "收到您的需求！已为您呼叫值班服务员，正前往您所在的 " + t + " 桌位，请稍候~";
        }

        String rawTable = request.getTableNumber() != null && !request.getTableNumber().trim().isEmpty()
                ? request.getTableNumber().trim()
                : "当前";
        String tableNum = rawTable.replaceAll("号?桌$", "");
        String tableLocationStr = "当前".equals(tableNum) ? "当前桌（等待服务员前往）" : (tableNum + "号桌（等待服务员前往）");

        List<String> actionTrace = List.of(
                "🔍 识别需求: " + serviceType,
                "🔔 呼叫服务员: 已向值班服务员广播待办",
                "📍 桌面定位: " + tableLocationStr
        );

        ServiceCardDTO serviceCard = ServiceCardDTO.builder()
                .icon(icon)
                .title("桌面专属服务")
                .status("PENDING")
                .statusDesc("服务员已接单前往")
                .tableNumber(rawTable)
                .tableId(request.getTableId())
                .serviceType(serviceType)
                .selfServiceTip(selfServiceTip)
                .createTime(java.time.LocalDateTime.now().toString())
                .build();

        return CustomerCopilotChatResponse.builder()
                .reply(reply)
                .intent(CustomerCopilotIntent.SERVICE_ASSISTANCE.name())
                .actionTrace(actionTrace)
                .serviceCard(serviceCard)
                .suggestionChips(List.of("加水", "拿餐具", "要纸巾", "买单"))
                .build();
    }

    /**
     * 识别健康禁忌与特殊体质/身体不适就餐咨询 (HEALTH_DIETARY_ADVISORY)
     * 覆盖：肚子不舒服、阑尾炎、肠胃炎、胃痛、腹泻、发烧、感冒、咽喉痛、上火、痛风、高血压、糖尿病、孕妇、不能吃辣等
     */
    private CustomerCopilotChatResponse checkHealthDietaryAdvisory(String msg, List<Dish> availableDishes) {
        if (msg == null || msg.trim().isEmpty()) return null;

        boolean isAppendicitis = msg.contains("阑尾") || msg.contains("盲肠") || msg.contains("右下腹");
        boolean isGastro = (msg.contains("肚子") && (msg.contains("不舒服") || msg.contains("难受") || msg.contains("疼") || msg.contains("痛") || msg.contains("胀")))
                || msg.contains("腹泻") || msg.contains("拉肚子") || msg.contains("拉稀") || msg.contains("肠胃")
                || msg.contains("胃疼") || msg.contains("胃痛") || msg.contains("胃胀") || msg.contains("胃不舒服")
                || msg.contains("胃难受") || msg.contains("胃炎") || msg.contains("胃溃疡") || msg.contains("消化不良")
                || msg.contains("反酸") || msg.contains("积食") || msg.contains("嗳气")
                || (msg.contains("不舒服") && (msg.contains("怎么吃") || msg.contains("吃什么") || msg.contains("推荐") || msg.contains("吃点啥")));
        boolean isColdFever = msg.contains("感冒") || msg.contains("发烧") || msg.contains("发热") || msg.contains("咳嗽")
                || msg.contains("咽喉") || msg.contains("喉咙") || msg.contains("嗓子") || msg.contains("上火")
                || msg.contains("口腔溃疡") || msg.contains("牙疼") || msg.contains("牙痛");
        boolean isGout = msg.contains("痛风") || msg.contains("尿酸");
        boolean isHyper = msg.contains("高血压") || msg.contains("血压高") || msg.contains("糖尿病") || msg.contains("血糖高")
                || msg.contains("控糖") || msg.contains("三高") || msg.contains("少盐");
        boolean isPregnant = msg.contains("孕妇") || msg.contains("怀孕") || msg.contains("孕期") || msg.contains("哺乳") || msg.contains("坐月子");
        boolean isNoSpicy = (msg.contains("不能吃辣") || msg.contains("吃不了辣") || msg.contains("一点辣") || msg.contains("不吃辣") || msg.contains("怕辣"))
                && !msg.contains("加辣") && !msg.contains("多辣");

        if (!isAppendicitis && !isGastro && !isColdFever && !isGout && !isHyper && !isPregnant && !isNoSpicy) {
            return null;
        }

        // 1. 阑尾炎专项处理 (Appendicitis Guard & Care)
        if (isAppendicitis) {
            String reply = "【🩺 健康关怀与就医提示】\n" +
                    "若您正处于急性阑尾炎发作期或伴有右下腹剧痛、发热、恶心等症状，请立即就医并遵医嘱禁食禁水，切勿强行进食加重肠道负担！\n" +
                    "若处于慢性期或手术恢复阶段，饮食原则应严格遵循：极清淡、软烂易消化、少油少盐、少渣无粗纤维。\n" +
                    "🚫 严格禁忌：坚决避开辛辣刺激（辣椒/花椒/大蒜）、高脂油腻（五花肉/油炸/红烧）、生冷生食及硬质干粮。\n" +
                    "为您在当前菜单中优选温和清淡菜品：";

            List<Dish> suitable = filterDishesForAppendicitis(availableDishes);
            return buildHealthAdvisoryResponse(
                    "HEALTH_ADVISORY",
                    "🩺 阑尾炎恢复期·清淡温润专选",
                    "急性发作期请立即就医禁食；恢复期宜清淡温热、软烂易消化、少油少渣。",
                    "严禁辛辣刺激、高脂油腻、生冷冷饮及坚硬粗渣食品。",
                    reply,
                    suitable,
                    "温润易消化，减轻肠道消化负担"
            );
        }

        // 2. 肠胃不适与胃疼/腹泻 (Gastrointestinal Care)
        if (isGastro) {
            String reply = "【🩺 肠胃呵护饮食建议】\n" +
                    "肚子不适或肠胃消化较弱时，胃肠道黏膜较为脆弱。建议选择温热、软烂、清润少油的流质或半流质食物（如热汤面、清炒蔬菜、清淡蛋汤或蒸肉），给肠胃减负并温和养胃。\n" +
                    "🚫 饮食禁忌：避开麻辣辛辣、油炸油腻、生冷冰饮、过酸过甜食品及浓茶咖啡。\n" +
                    "为您在当前菜单中优选养胃清润菜品：";

            List<Dish> suitable = filterDishesForGastro(availableDishes);
            return buildHealthAdvisoryResponse(
                    "HEALTH_ADVISORY",
                    "🩺 肠胃呵护·暖胃温和易消化",
                    "建议进食温和软烂、少油少盐食品，多喝温开水，减轻肠胃消化负担。",
                    "忌麻辣辛辣、油腻油炸、生冷冰饮及过酸过甜刺激。",
                    reply,
                    suitable,
                    "少油少盐清淡暖胃，软烂好吸收"
            );
        }

        // 3. 感冒发烧与咽痛上火 (Cold, Fever, Sore Throat)
        if (isColdFever) {
            String reply = "【💡 清润降火饮食关怀】\n" +
                    "感冒、发烧或上火咽痛期间，体内代谢加快且咽喉黏膜充血。饮食宜清淡多汁、富含维生素与优质蛋白质，帮助补充能量与水分并清热解毒。\n" +
                    "🚫 饮食禁忌：忌食辛辣油炸、过咸烧烤、过甜厚重菜品。\n" +
                    "为您在当前菜单中推荐清润温和菜品：";

            List<Dish> suitable = filterDishesForColdFever(availableDishes);
            return buildHealthAdvisoryResponse(
                    "HEALTH_ADVISORY",
                    "💡 清润降火·营养温和推荐",
                    "多喝温水，宜食多汁清爽、高蛋白少油菜品，帮助身体舒缓恢复。",
                    "避开辛辣刺激、高温油炸与重油重盐食物。",
                    reply,
                    suitable,
                    "清淡少盐富含营养，清润舒缓咽喉"
            );
        }

        // 4. 痛风与高尿酸 (Gout Care)
        if (isGout) {
            String reply = "【🥗 低嘌呤健康饮食指导】\n" +
                    "痛风或尿酸偏高时，需严格控制外源性嘌呤摄入。建议选择新鲜清炒时蔬、鸡蛋、素食面点等低嘌呤食材，并多饮用温开水促进尿酸排泄。\n" +
                    "🚫 严格禁忌：严禁海鲜水产、动物内脏、浓肉汤、烧烤及含酒精饮品。\n" +
                    "为您在当前菜单中优选低嘌呤健康菜品：";

            List<Dish> suitable = filterDishesForGout(availableDishes);
            return buildHealthAdvisoryResponse(
                    "HEALTH_ADVISORY",
                    "🥗 低嘌呤·清爽健康轻选",
                    "严格控制嘌呤摄入，多喝温水促进代谢，荤腥油腻减量。",
                    "严禁海鲜、动物内脏、浓高汤、烧烤与酒精。",
                    reply,
                    suitable,
                    "低嘌呤植物营养，清爽低负担"
            );
        }

        // 5. 高血压与糖尿病三高 (Hypertension & Diabetes)
        if (isHyper) {
            String reply = "【🥗 低盐控糖慢碳指导】\n" +
                    "高血压或控糖人群宜坚持“低盐低油、高纤慢碳、优质蛋白”原则。建议以新鲜绿叶时蔬、清蒸瘦肉、清淡面食为主。\n" +
                    "🚫 饮食禁忌：避免重盐重酱、高糖甜点甜饮、油炸肥腻红肉。\n" +
                    "为您在当前菜单中优选清淡低钠菜品：";

            List<Dish> suitable = filterDishesForHypertension(availableDishes);
            return buildHealthAdvisoryResponse(
                    "HEALTH_ADVISORY",
                    "🥗 低盐低糖·慢碳营养专选",
                    "少油少盐少糖，多摄入膳食纤维与优质白肉蛋白。",
                    "避开红烧重油、糖醋甜酱、腌制重盐及高糖饮品。",
                    reply,
                    suitable,
                    "少盐低脂营养均衡，平稳血糖血压"
            );
        }

        // 6. 孕产妇与哺乳期 (Maternal Care)
        if (isPregnant) {
            String reply = "【🌸 孕产期温和营养关怀】\n" +
                    "孕产期需注重食材全熟卫生与全面营养补充，推荐温和少油、富含蛋白质与维生素的清蒸、蒸煮及家常温热菜品。\n" +
                    "🚫 饮食禁忌：坚决禁食生冷刺身、半熟蛋、辛辣过咸食物及酒精咖啡因。\n" +
                    "为您在当前菜单中优选母婴适宜健康菜品：";

            List<Dish> suitable = filterDishesForPregnant(availableDishes);
            return buildHealthAdvisoryResponse(
                    "HEALTH_ADVISORY",
                    "🌸 孕产关怀·温和营养精选",
                    "确保全熟卫生，均衡摄取蛋白质与矿物质，少油少刺激。",
                    "严禁生冷刺身、未全熟食品、过辣过咸及含酒精饮品。",
                    reply,
                    suitable,
                    "全熟温和高营养，健康安心"
            );
        }

        // 7. 完全不辣 / 怕辣 (No Spicy)
        String reply = "【🌿 原汁原味·完全不辣精选】\n" +
                "为您从当前菜单中剔除所有带辣、红油与辛辣菜品，精选咸鲜清爽、原汁原味的招牌美味：";
        List<Dish> suitable = filterDishesForNoSpicy(availableDishes);
        return buildHealthAdvisoryResponse(
                "HEALTH_ADVISORY",
                "🌿 鲜香原味·完全不辣专选",
                "100% 不含辣椒与刺激香辛料，老少皆宜。",
                "排除所有川湘麻辣、微辣与辛辣菜品。",
                reply,
                suitable,
                "鲜香清爽完全不辣，口感柔和"
        );
    }

    /**
     * 处理“怎么吃/今天吃什么/吃点啥好/怎么搭配”泛就餐咨询
     */
    private CustomerCopilotChatResponse handleGeneralDiningConsultation(String msg, List<Dish> availableDishes) {
        if (availableDishes == null || availableDishes.isEmpty()) {
            return CustomerCopilotChatResponse.builder()
                    .reply("为您推荐本店热销招牌菜品，您可以浏览菜单挑选心仪美味~")
                    .intent(CustomerCopilotIntent.RECOMMENDATION_QUERY.name())
                    .suggestionChips(List.of("推荐招牌菜", "清淡不辣的菜", "呼叫服务员"))
                    .build();
        }

        // 荤素搭配：精选 1荤 + 1素 + 1主食/汤面
        Dish meatDish = availableDishes.stream()
                .filter(d -> d.getCategory() != null && (d.getCategory().contains("家常") || d.getCategory().contains("米饭") || d.getCategory().contains("粤菜") || d.getCategory().contains("高蛋白")))
                .max((a, b) -> Integer.compare(a.getSales() != null ? a.getSales() : 0, b.getSales() != null ? b.getSales() : 0))
                .orElse(availableDishes.get(0));

        Dish vegDish = availableDishes.stream()
                .filter(d -> (d.getCategory() != null && d.getCategory().contains("素")) || (d.getName() != null && (d.getName().contains("时蔬") || d.getName().contains("蔬菜"))))
                .findFirst()
                .orElse(null);

        Dish stapleDish = availableDishes.stream()
                .filter(d -> (d.getCategory() != null && d.getCategory().contains("面")) || (d.getName() != null && d.getName().contains("面")))
                .findFirst()
                .orElse(null);

        List<Dish> comboList = new ArrayList<>();
        if (meatDish != null) comboList.add(meatDish);
        if (vegDish != null && !comboList.contains(vegDish)) comboList.add(vegDish);
        if (stapleDish != null && !comboList.contains(stapleDish)) comboList.add(stapleDish);

        if (comboList.isEmpty()) {
            comboList = availableDishes.stream().limit(3).toList();
        }

        List<RecommendationCardDTO.Item> items = new ArrayList<>();
        List<String> chips = new ArrayList<>();
        List<String> itemDescs = new ArrayList<>();

        for (Dish d : comboList) {
            String tag = (d.getCategory() != null ? d.getCategory() : "特色美味");
            String reason = (d.getDescription() != null && !d.getDescription().isEmpty()) ? d.getDescription() : "主厨推荐搭配";
            items.add(RecommendationCardDTO.Item.builder()
                    .dishId(d.getId())
                    .name(d.getName())
                    .price(d.getPrice() != null ? d.getPrice() : BigDecimal.ZERO)
                    .imageUrl(d.getImageUrl() != null ? d.getImageUrl() : "")
                    .tag(tag)
                    .reason(reason)
                    .build());
            chips.add("来一份" + d.getName());
            itemDescs.add("【" + d.getName() + "】(¥" + d.getPrice() + ")");
        }

        chips.add("换一批推荐");
        chips.add("呼叫服务员");

        String reply = "🌟 为您精选科学营养的【一荤一素一主食】主厨搭配方案：\n" +
                String.join("、", itemDescs) + "。\n" +
                "荤素搭配、营养均衡。您可以直接点击卡片加购，或告诉我“来一份" + comboList.get(0).getName() + "”~";

        RecommendationCardDTO card = RecommendationCardDTO.builder()
                .type("BALANCED_COMBO")
                .title("🌟 今日就餐·主厨精选营养搭配")
                .healthTip("建议荤素搭配，摄入充足膳食纤维与优质蛋白质，饱腹又健康。")
                .items(items)
                .build();

        return CustomerCopilotChatResponse.builder()
                .reply(reply)
                .intent(CustomerCopilotIntent.RECOMMENDATION_QUERY.name())
                .recommendationCard(card)
                .suggestionChips(chips)
                .build();
    }

    private List<Dish> filterDishesForAppendicitis(List<Dish> dishes) {
        if (dishes == null || dishes.isEmpty()) return Collections.emptyList();
        List<Dish> list = dishes.stream()
                .filter(d -> !isSpicy(d) && !isHeavyGreasy(d))
                .sorted((a, b) -> Integer.compare(getMildDigestibleScore(b), getMildDigestibleScore(a)))
                .limit(3)
                .toList();
        if (list.isEmpty()) {
            return dishes.stream().filter(d -> !isSpicy(d)).limit(3).toList();
        }
        return list;
    }

    private List<Dish> filterDishesForGastro(List<Dish> dishes) {
        if (dishes == null || dishes.isEmpty()) return Collections.emptyList();
        List<Dish> list = dishes.stream()
                .filter(d -> !isSpicy(d) && !isHeavyGreasy(d))
                .sorted((a, b) -> Integer.compare(getMildDigestibleScore(b), getMildDigestibleScore(a)))
                .limit(3)
                .toList();
        if (list.isEmpty()) {
            return dishes.stream().filter(d -> !isSpicy(d)).limit(3).toList();
        }
        return list;
    }

    private List<Dish> filterDishesForColdFever(List<Dish> dishes) {
        if (dishes == null || dishes.isEmpty()) return Collections.emptyList();
        return dishes.stream()
                .filter(d -> !isSpicy(d) && !isHeavyGreasy(d))
                .sorted((a, b) -> {
                    String nameA = a.getName() != null ? a.getName() : "";
                    String nameB = b.getName() != null ? b.getName() : "";
                    int scoreA = (nameA.contains("汤") || nameA.contains("面") || nameA.contains("蔬") ? 30 : 0) + (a.getTaste() != null && a.getTaste().contains("清淡") ? 20 : 0);
                    int scoreB = (nameB.contains("汤") || nameB.contains("面") || nameB.contains("蔬") ? 30 : 0) + (b.getTaste() != null && b.getTaste().contains("清淡") ? 20 : 0);
                    return Integer.compare(scoreB, scoreA);
                })
                .limit(3)
                .toList();
    }

    private List<Dish> filterDishesForGout(List<Dish> dishes) {
        if (dishes == null || dishes.isEmpty()) return Collections.emptyList();
        return dishes.stream()
                .filter(d -> {
                    String name = d.getName() != null ? d.getName() : "";
                    String cat = d.getCategory() != null ? d.getCategory() : "";
                    boolean isSeafoodOrMeatBroth = name.contains("鱼") || name.contains("虾") || name.contains("蟹")
                            || name.contains("肉") || name.contains("排骨") || name.contains("牛") || name.contains("内脏")
                            || cat.contains("川湘");
                    return !isSeafoodOrMeatBroth && !isSpicy(d);
                })
                .limit(3)
                .toList();
    }

    private List<Dish> filterDishesForHypertension(List<Dish> dishes) {
        if (dishes == null || dishes.isEmpty()) return Collections.emptyList();
        return dishes.stream()
                .filter(d -> !isSpicy(d) && !isHeavyGreasy(d))
                .filter(d -> d.getTaste() == null || !d.getTaste().contains("甜"))
                .limit(3)
                .toList();
    }

    private List<Dish> filterDishesForPregnant(List<Dish> dishes) {
        if (dishes == null || dishes.isEmpty()) return Collections.emptyList();
        return dishes.stream()
                .filter(d -> !isSpicy(d) && (d.getCategory() == null || !d.getCategory().contains("冷")))
                .limit(3)
                .toList();
    }

    private List<Dish> filterDishesForNoSpicy(List<Dish> dishes) {
        if (dishes == null || dishes.isEmpty()) return Collections.emptyList();
        return dishes.stream()
                .filter(d -> !isSpicy(d))
                .sorted((a, b) -> Integer.compare(b.getSales() != null ? b.getSales() : 0, a.getSales() != null ? a.getSales() : 0))
                .limit(3)
                .toList();
    }

    private boolean isSpicy(Dish d) {
        if (d == null) return false;
        String name = d.getName() != null ? d.getName() : "";
        String taste = d.getTaste() != null ? d.getTaste() : "";
        String cat = d.getCategory() != null ? d.getCategory() : "";
        String desc = d.getDescription() != null ? d.getDescription() : "";
        String tags = d.getTags() != null ? d.getTags() : "";
        String all = (name + " " + taste + " " + cat + " " + desc + " " + tags).toLowerCase();
        return all.contains("辣") || all.contains("椒") || all.contains("水煮") || all.contains("火锅")
                || all.contains("麻婆") || all.contains("咖喱") || all.contains("毛血旺") || all.contains("水煮鱼");
    }

    private boolean isHeavyGreasy(Dish d) {
        if (d == null) return false;
        String name = d.getName() != null ? d.getName() : "";
        String taste = d.getTaste() != null ? d.getTaste() : "";
        String desc = d.getDescription() != null ? d.getDescription() : "";
        String all = (name + " " + taste + " " + desc).toLowerCase();
        return all.contains("五花肉") || all.contains("红烧") || all.contains("炸") || all.contains("烤")
                || all.contains("肥") || all.contains("排骨") || all.contains("牛排") || all.contains("香锅");
    }

    private int getMildDigestibleScore(Dish d) {
        if (d == null) return 0;
        int score = 0;
        String name = d.getName() != null ? d.getName() : "";
        String cat = d.getCategory() != null ? d.getCategory() : "";
        String taste = d.getTaste() != null ? d.getTaste() : "";

        if (name.contains("面") || name.contains("粥") || cat.contains("面")) score += 50;
        if (name.contains("时蔬") || name.contains("青菜") || name.contains("蔬菜") || cat.contains("素")) score += 40;
        if (name.contains("蛋") || name.contains("蒸") || cat.contains("儿童")) score += 35;
        if (taste.contains("清淡") || taste.contains("原味")) score += 30;
        if (cat.contains("减脂") || cat.contains("粤菜")) score += 20;
        if (d.getSales() != null) score += Math.min(20, d.getSales() / 10);
        return score;
    }

    private CustomerCopilotChatResponse buildHealthAdvisoryResponse(
            String cardType,
            String cardTitle,
            String healthTip,
            String avoidTip,
            String headerReply,
            List<Dish> dishes,
            String defaultReason) {

        List<RecommendationCardDTO.Item> items = new ArrayList<>();
        List<String> dishNames = new ArrayList<>();
        List<String> chips = new ArrayList<>();

        if (dishes != null && !dishes.isEmpty()) {
            for (Dish d : dishes) {
                String tag = (d.getTaste() != null && !d.getTaste().isEmpty()) ? d.getTaste() : "清淡温和";
                String reason = (d.getDescription() != null && !d.getDescription().isEmpty()) ? d.getDescription() : defaultReason;
                items.add(RecommendationCardDTO.Item.builder()
                        .dishId(d.getId())
                        .name(d.getName())
                        .price(d.getPrice() != null ? d.getPrice() : BigDecimal.ZERO)
                        .imageUrl(d.getImageUrl() != null ? d.getImageUrl() : "")
                        .tag(tag)
                        .reason(reason)
                        .build());
                dishNames.add("【" + d.getName() + "】(¥" + d.getPrice() + ")");
                chips.add("来一份" + d.getName());
            }
        }

        chips.add("倒一杯温水");
        chips.add("呼叫服务员");

        String fullReply = headerReply;
        if (!dishNames.isEmpty()) {
            fullReply += "\n" + String.join("、", dishNames) + "。\n您可以直接点击下方卡片加入购物车，或告诉我“来一份" + dishes.get(0).getName() + "”~";
        }

        RecommendationCardDTO card = RecommendationCardDTO.builder()
                .type(cardType)
                .title(cardTitle)
                .healthTip(healthTip)
                .avoidTip(avoidTip)
                .items(items)
                .build();

        return CustomerCopilotChatResponse.builder()
                .reply(fullReply)
                .intent(CustomerCopilotIntent.HEALTH_DIETARY_ADVISORY.name())
                .recommendationCard(card)
                .suggestionChips(chips)
                .build();
    }
}
