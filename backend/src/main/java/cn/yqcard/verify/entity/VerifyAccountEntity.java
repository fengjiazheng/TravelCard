package cn.yqcard.verify.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 核销端账号（检票员 / 景区管理员）t_verify_account（文档 6.3.5）。【基座文件，只读】
 */
@Data
@TableName("t_verify_account")
public class VerifyAccountEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 登录账号，4~20 位字母数字 */
    private String account;
    /** bcrypt 哈希；接口返回时一律隐藏 */
    @JsonIgnore
    private String pwdHash;
    private String realName;
    /** 绑定唯一景区；服务端据此强制校验 */
    private Long merchantId;
    /** 1 检票员 2 景区管理员 */
    private Integer role;
    /** 1 启用 0 停用 */
    private Integer status;
    /** 是否已修改初始密码；为 0 时登录后强制改密 */
    private Integer pwdChanged;
    /** 改密 / 停用 / 重置后 +1，使旧 token 失效 */
    private Integer tokenVersion;
    private Integer failCount;
    private LocalDateTime lockUntil;
    private LocalDateTime lastLoginTime;
    private String lastLoginIp;
    /** 创建人（后台账号 id） */
    private Long createBy;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
