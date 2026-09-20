package com.example.foodrecommend.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.foodrecommend.common.BusinessException;
import com.example.foodrecommend.dto.LoginDTO;
import com.example.foodrecommend.dto.LoginResultDTO;
import com.example.foodrecommend.entity.User;
import com.example.foodrecommend.mapper.UserMapper;
import com.example.foodrecommend.security.JwtTokenProvider;
import com.example.foodrecommend.security.PrivacyCryptoService;
import com.example.foodrecommend.service.UserService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class UserServiceImpl implements UserService {

    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider jwtTokenProvider;
    private final OkHttpClient httpClient;
    private final PrivacyCryptoService privacyCryptoService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    // 微信API直连客户端（不走代理，否则IP白名单校验失败）
    private final OkHttpClient directClient = new OkHttpClient.Builder()
            .connectTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
            .build();

    @Value("${wx.appid:}")
    private String wxAppId;
    @Value("${wx.secret:}")
    private String wxSecret;

    @Override
    public LoginResultDTO wxLogin(String code) {
        String openid;
        // 开发/测试模式：未配置 appid/secret 或 code 为 mock_/dev_ 前缀时使用 mock openid
        if (wxAppId == null || wxAppId.isBlank() || wxSecret == null || wxSecret.isBlank() || wxSecret.startsWith("YOUR_")
                || (code != null && (code.startsWith("dev_") || code.startsWith("mock_")))) {
            String cleaned = code.replaceAll("[^a-zA-Z0-9]", "");
            openid = "dev_" + (cleaned.isEmpty() ? "anonymous" : cleaned.substring(0, Math.min(cleaned.length(), 20)));
            log.info("开发模式微信登录, mock openid: {}", openid);
        } else {
            try {
                String url = "https://api.weixin.qq.com/sns/jscode2session"
                        + "?appid=" + wxAppId
                        + "&secret=" + wxSecret
                        + "&js_code=" + code
                        + "&grant_type=authorization_code";

                Request request = new Request.Builder().url(url).get().build();
                try (Response response = directClient.newCall(request).execute()) {
                    if (response.body() == null) {
                        throw new BusinessException("微信登录失败：无响应");
                    }
                    JsonNode json = objectMapper.readTree(response.body().string());
                    if (json.has("errcode") && json.get("errcode").asInt() != 0) {
                        log.error("微信 jscode2session 失败: {}", json);
                        throw new BusinessException("微信登录失败: " + json.path("errmsg").asText());
                    }
                    openid = json.get("openid").asText();
                    log.info("微信 openid: {}", openid);
                }
            } catch (BusinessException e) {
                throw e;
            } catch (Exception e) {
                log.error("调用微信登录接口异常", e);
                throw new BusinessException("微信登录服务不可用: " + e.getMessage());
            }
        }

        // 根据 openid 查找已有用户
        User user = userMapper.selectOne(
                new LambdaQueryWrapper<User>().eq(User::getOpenid, openid)
        );

        if (user == null) {
            // 自动注册新顾客（严格隔离服务员与顾客身份）
            user = new User();
            user.setOpenid(openid);
            
            // 随机生成用户名，不包含 openid 信息，循环校验唯一性
            String randomUsername;
            while (true) {
                randomUsername = "wx_" + UUID.randomUUID().toString().replaceAll("-", "").substring(0, 10);
                Long count = userMapper.selectCount(new LambdaQueryWrapper<User>().eq(User::getUsername, randomUsername));
                if (count == null || count == 0) {
                    break;
                }
            }
            user.setUsername(randomUsername);
            user.setRealName(privacyCryptoService.encryptNullable("微信顾客"));
            user.setPassword(passwordEncoder.encode(UUID.randomUUID().toString()));
            user.setRole("CUSTOMER");
            user.setStatus(1);
            userMapper.insert(user);
            log.info("微信新用户自动注册(顾客): id={}, openid={}", user.getId(), openid);
        }

        if (user.getStatus() != null && user.getStatus() == 0) {
            throw new BusinessException("账号已被禁用，请联系管理员");
        }

        // 微信登录仅作为顾客身份，强制颁发 CUSTOMER 角色，杜绝越权
        String effectiveRole = "CUSTOMER".equals(user.getRole()) ? user.getRole() : "CUSTOMER";
        String token = jwtTokenProvider.generateToken(user.getId(), user.getUsername(), effectiveRole);

        LoginResultDTO result = new LoginResultDTO();
        result.setToken(token);
        result.setUserId(user.getId());
        result.setUsername(user.getUsername());
        result.setRealName(privacyCryptoService.decryptNullable(user.getRealName()));
        result.setRole(effectiveRole);
        result.setPhone(privacyCryptoService.decryptNullable(user.getPhone()));
        return result;
    }

    @Override
    public LoginResultDTO login(LoginDTO loginDTO) {
        User user = userMapper.selectOne(
                new LambdaQueryWrapper<User>()
                        .eq(User::getUsername, loginDTO.getUsername())
        );

        if (user == null) {
            throw new BusinessException("用户名或密码错误");
        }

        if (user.getStatus() != null && user.getStatus() == 0) {
            throw new BusinessException("账号已被禁用，请联系管理员");
        }

        if (!passwordEncoder.matches(loginDTO.getPassword(), user.getPassword())) {
            throw new BusinessException("用户名或密码错误");
        }

        String token = jwtTokenProvider.generateToken(user.getId(), user.getUsername(), user.getRole());

        LoginResultDTO result = new LoginResultDTO();
        result.setToken(token);
        result.setUserId(user.getId());
        result.setUsername(user.getUsername());
        result.setRealName(privacyCryptoService.decryptNullable(user.getRealName()));
        result.setRole(user.getRole());
        result.setPhone(privacyCryptoService.decryptNullable(user.getPhone()));
        return result;
    }

    @Override
    public User createWaiter(String username, String password, String realName, String phone) {
        if (username == null || username.trim().isEmpty()) {
            throw new BusinessException("用户名不能为空");
        }
        if (password == null || password.length() < 6) {
            throw new BusinessException("密码长度不能少于6位");
        }
        if (password.length() > 64) {
            throw new BusinessException("密码长度不能超过64位");
        }
        // 检查用户名是否已存在
        User existing = userMapper.selectOne(
                new LambdaQueryWrapper<User>().eq(User::getUsername, username)
        );
        if (existing != null) {
            throw new BusinessException("用户名已存在");
        }

        User user = new User();
        user.setUsername(username);
        user.setPassword(passwordEncoder.encode(password));
        user.setRealName(privacyCryptoService.encryptNullable(realName != null ? realName : username));
        user.setRole("WAITER");
        user.setPhone(privacyCryptoService.encryptNullable(phone));
        user.setStatus(1);

        userMapper.insert(user);
        log.info("创建员工账号成功: {}", username);
        return decryptUserForResponse(user);
    }

    @Override
    public List<User> listWaiters() {
        List<User> users = userMapper.selectList(
                new LambdaQueryWrapper<User>()
                        .eq(User::getRole, "WAITER")
                        .orderByDesc(User::getCreateTime)
        );

        // 自动识别历史误入服务员列表的微信临时顾客账号，矫正其角色为 CUSTOMER
        List<User> validWaiters = new java.util.ArrayList<>();
        for (User u : users) {
            if (u.getUsername() != null && u.getUsername().startsWith("wx_") && u.getOpenid() != null) {
                u.setRole("CUSTOMER");
                userMapper.updateById(u);
                log.info("已自动修正微信临时用户[{}]角色为 CUSTOMER", u.getUsername());
            } else {
                validWaiters.add(u);
            }
        }

        // 保证小程序端服务员工号 waiter1 存在，便于开箱即用
        boolean hasWaiter1 = validWaiters.stream().anyMatch(w -> "waiter1".equalsIgnoreCase(w.getUsername()));
        if (!hasWaiter1) {
            User existingWaiter1 = userMapper.selectOne(new LambdaQueryWrapper<User>().eq(User::getUsername, "waiter1"));
            if (existingWaiter1 == null) {
                try {
                    User waiter1 = createWaiter("waiter1", "123456", "服务员一号", "13800000001");
                    validWaiters.add(0, waiter1);
                } catch (Exception ex) {
                    log.warn("初始化默认服务员 waiter1 失败: {}", ex.getMessage());
                }
            } else {
                if (!"WAITER".equals(existingWaiter1.getRole())) {
                    existingWaiter1.setRole("WAITER");
                    userMapper.updateById(existingWaiter1);
                }
                validWaiters.add(0, existingWaiter1);
            }
        }

        return validWaiters.stream().map(this::decryptUserForResponse).toList();
    }

    @Override
    public void resetPassword(Long id, String newPassword) {
        if (id == null) {
            throw new BusinessException("员工ID不能为空");
        }
        if (newPassword == null || newPassword.trim().length() < 6) {
            throw new BusinessException("新密码长度不能少于6位");
        }
        if (newPassword.length() > 64) {
            throw new BusinessException("新密码长度不能超过64位");
        }
        User user = userMapper.selectById(id);
        if (user == null) {
            throw new BusinessException("员工账号不存在");
        }
        user.setPassword(passwordEncoder.encode(newPassword.trim()));
        userMapper.updateById(user);
        log.info("管理员已成功重置员工[{}]登录密码", user.getUsername());
    }

    @Override
    public User updateWaiter(Long id, String realName, String phone) {
        if (id == null) {
            throw new BusinessException("员工ID不能为空");
        }
        User user = userMapper.selectById(id);
        if (user == null) {
            throw new BusinessException("员工账号不存在");
        }
        if (realName != null && !realName.trim().isEmpty()) {
            user.setRealName(privacyCryptoService.encryptNullable(realName.trim()));
        }
        if (phone != null) {
            user.setPhone(privacyCryptoService.encryptNullable(phone.trim()));
        }
        userMapper.updateById(user);
        log.info("管理员已更新员工[{}]基本资料", user.getUsername());
        return decryptUserForResponse(user);
    }

    @Override
    public void updateStatus(Long id, Integer status) {
        User user = userMapper.selectById(id);
        if (user == null) {
            throw new BusinessException("用户不存在");
        }
        if ("OWNER".equals(user.getRole())) {
            throw new BusinessException("不能修改管理员账号状态");
        }
        user.setStatus(status);
        userMapper.updateById(user);
    }

    @Override
    public void deleteWaiter(Long id) {
        User user = userMapper.selectById(id);
        if (user == null) {
            throw new BusinessException("用户不存在");
        }
        if ("OWNER".equals(user.getRole())) {
            throw new BusinessException("不能删除管理员账号");
        }
        userMapper.deleteById(id);
    }

    @Override
    public User getById(Long id) {
        return decryptUserForResponse(userMapper.selectById(id));
    }

    @Override
    public User updateProfile(Long id, String realName, String phone) {
        User user = userMapper.selectById(id);
        if (user == null) {
            throw new BusinessException("用户不存在");
        }
        if (realName != null) {
            user.setRealName(privacyCryptoService.encryptNullable(realName));
        }
        if (phone != null) {
            user.setPhone(privacyCryptoService.encryptNullable(phone));
        }
        userMapper.updateById(user);
        return decryptUserForResponse(user);
    }

    private User decryptUserForResponse(User user) {
        if (user == null) {
            return null;
        }
        User copy = new User();
        copy.setId(user.getId());
        copy.setUsername(user.getUsername());
        copy.setPassword(null); // 出于安全，响应脱敏密码
        
        String decryptedRealName = privacyCryptoService.decryptNullable(user.getRealName());
        // 若解密失败仍带 enc:v1: 前缀，或为空，做优雅降级呈现，绝不向前端暴露内部密文乱码
        if (decryptedRealName == null || decryptedRealName.trim().isEmpty() || decryptedRealName.startsWith("enc:v1:")) {
            if (user.getUsername() != null && !user.getUsername().startsWith("wx_")) {
                decryptedRealName = "服务员 (" + user.getUsername() + ")";
            } else {
                decryptedRealName = "微信服务员";
            }
        }
        copy.setRealName(decryptedRealName);
        copy.setRole(user.getRole());

        String decryptedPhone = privacyCryptoService.decryptNullable(user.getPhone());
        if (decryptedPhone != null && decryptedPhone.startsWith("enc:v1:")) {
            decryptedPhone = null;
        }
        copy.setPhone(decryptedPhone);

        copy.setOpenid(user.getOpenid());
        copy.setUnionid(user.getUnionid());
        copy.setStatus(user.getStatus());
        copy.setCreateTime(user.getCreateTime());
        copy.setUpdateTime(user.getUpdateTime());
        return copy;
    }
}
