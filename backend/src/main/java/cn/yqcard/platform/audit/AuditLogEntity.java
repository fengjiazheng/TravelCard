package cn.yqcard.platform.audit;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 审计日志 t_audit_log（只追加，不可编辑、不可删除）。 */
@Data
@TableName("t_audit_log")
public class AuditLogEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 1 后台用户 2 核销端账号 3 系统 */
    private Integer operatorType;
    private Long operatorId;
    private String operatorName;
    private String action;
    private String targetType;
    private String targetId;
    /** JSON 字符串；MySQL JSON 列可直接接收字符串 */
    private String beforeJson;
    private String afterJson;
    private String summary;
    private String traceId;
    private String ip;
    private LocalDateTime createTime;
}
