package cn.yqcard.channel.registry;

import cn.yqcard.channel.registry.dto.CreateChannelCmd;
import cn.yqcard.channel.registry.dto.UpdateChannelCmd;
import cn.yqcard.channel.registry.vo.ChannelCreatedVo;
import cn.yqcard.channel.registry.vo.ChannelItemVo;
import cn.yqcard.channel.vo.ChannelAckVo;
import cn.yqcard.common.ApiResponse;
import cn.yqcard.common.PageResult;
import cn.yqcard.platform.admin.AdminUserService;
import cn.yqcard.framework.security.RequireAdminRole;
import jakarta.validation.Valid;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 后台 · 工会单位管理（文档 7.2.4 #85~#87，权限 O/S：运营与超管；财务 2002）。
 */
@RestController
@RequestMapping("/api/v1/admin/channels")
@Validated
@RequireAdminRole({AdminUserService.ROLE_OPERATOR})
public class ChannelAdminController {
    private final ChannelService channelService;

    public ChannelAdminController(ChannelService channelService) {
        this.channelService = channelService;
    }

    /** #85 工会单位列表。 */
    @GetMapping
    public ApiResponse<PageResult<ChannelItemVo>> list(@RequestParam(required = false) Integer status,
                                                        @RequestParam(required = false) Long pageNo,
                                                        @RequestParam(required = false) Long pageSize) {
        return ApiResponse.ok(channelService.page(status, pageNo, pageSize));
    }

    /** #86 新增单位（建档），返回邀请码与入口链接。 */
    @PostMapping
    public ApiResponse<ChannelCreatedVo> create(@RequestBody @Valid CreateChannelCmd cmd) {
        var channel = channelService.create(cmd);
        return ApiResponse.ok(new ChannelCreatedVo(channel.getId(), channel.getInviteCode(),
                channelService.entryUrl(channel.getInviteCode())));
    }

    /** #87 编辑单位（停用 / 启用、改经办人等），写审计。 */
    @PutMapping("/{id}")
    public ApiResponse<ChannelAckVo> update(@PathVariable long id, @RequestBody UpdateChannelCmd cmd) {
        channelService.update(id, cmd);
        return ApiResponse.ok(ChannelAckVo.accepted());
    }
}
