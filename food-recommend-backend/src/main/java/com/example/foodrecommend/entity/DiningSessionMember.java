package com.example.foodrecommend.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("dining_session_member")
public class DiningSessionMember {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String sessionId;
    private String openid;
    private String phone;
    private String nickName;
    private String avatarUrl;
    private String role;
    private LocalDateTime createTime;
}
