package cn.yqcard.channel.registry;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;
import lombok.ToString;

import java.time.LocalDateTime;

/**
 * 渠道单位 t_channel（本期只有工会）。
 *
 * <p>{@code contactMobile} 是 AES-256 密文，{@code contactMobileTail} 是后 4 位明文（检索用）；
 * 明文只在校验与脱敏时短暂出现，不进日志、不进审计、不进接口返回。
 */
@Data
@TableName("t_channel")
public class ChannelEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String channelName;
    /** 1 工会 2 企业 3 学校 4 社区 */
    private Integer unitType;
    private String contactName;
    /** 经办人手机号密文（CryptoService.encrypt） */
    @JsonIgnore
    @ToString.Exclude
    private String contactMobile;
    private String contactMobileTail;
    /** 入口链接邀请码，如 YQGH001 */
    private String inviteCode;
    /** 1 启用 0 停用 */
    private Integer status;
    private String remark;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
