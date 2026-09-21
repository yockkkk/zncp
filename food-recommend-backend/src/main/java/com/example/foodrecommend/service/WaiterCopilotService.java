package com.example.foodrecommend.service;

import com.example.foodrecommend.dto.copilot.*;
import com.example.foodrecommend.security.UserPrincipal;

public interface WaiterCopilotService {

    /** 解析并执行自然语言服务员高频指令 */
    WaiterCopilotCommandResponse executeCommand(WaiterCopilotCommandRequest request, UserPrincipal principal);

    /** 桌台菜品催单：催单广播已废除（不发送 DISH_RUSH），仅返回安抚性受理回执 */
    RushOrderVO rushOrder(RushOrderRequest request, UserPrincipal principal);

    /** 审核顾客退菜申请并广播 DISH_RETURN_AUDIT_RESULT */
    DishReturnAuditVO auditDishReturn(DishReturnAuditRequest request, UserPrincipal principal);

    /** 服务员桌台迁移（换桌）并广播 TABLE_TRANSFER */
    TableTransferVO transferTable(TableTransferRequest request, UserPrincipal principal);
}
