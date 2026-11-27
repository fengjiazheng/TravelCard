package cn.yqcard.platform.admin;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;

import java.time.LocalDateTime;

/** 后台账号 t_admin_user。 */
@Data
@TableName("t_admin_user")
public class AdminUserEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String name;
    private String account;
    /** bcrypt 哈希；接口返回时一律隐藏 */
    @JsonIgnore
    private String pwdHash;
    /** SUPER_ADMIN / OPERATOR / FINANCE */
    private String roleCode;
    /** 1 启用 0 停用 */
    private Integer status;
    private Integer tokenVersion;
    private Integer failCount;
    private LocalDateTime lockUntil;
    private LocalDateTime lastLoginTime;
    private String lastLoginIp;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
