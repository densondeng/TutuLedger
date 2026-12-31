# 应用图标素材

设置中的“应用图标”内置下列 6 款线条小狗图片，默认使用 E 款“兔耳小狗”。

角色形象出自 moonlab_studio。以下图片取自转载页对应的搜索缩略图，尚未核实原作者发布出处。图像权利归原权利人所有，不随本项目代码的 Apache 2.0 许可证授权。

| 选项 | 名称 | 素材尺寸 | 转载来源 |
| --- | --- | --- | --- |
| A | 小金毛挥手 | 400 × 400 | [来源](https://www.duitang.com/album/?id=115794818) |
| B | 马尔济斯送爱心 | 400 × 400 | [来源](https://www.duitang.com/album/?id=119676006) |
| C | 双狗滑板车 | 474 × 472 | [来源](https://www.duitang.com/blog/?id=1508142009) |
| D | 小狗厨师 | 400 × 400 | [来源](https://www.duitang.com/blog/?id=1483595975) |
| E | 兔耳小狗 | 474 × 474 | [来源](https://www.duitang.com/blog/?id=1528481107) |
| F | 开心庆祝 | 440 × 440 | [来源](https://www.duitang.com/blog/?id=1402045313) |

图标适配保留所选图片内容，在外侧增加背景以容纳系统的圆形或圆角外框，D 款延续黄色格纹。

- `drawable-nodpi/app_icon_*.webp` 用于设置中的预览。
- `drawable-nodpi/launcher_icon_*.webp` 用于系统自适应图标，包含外框裁剪所需的背景空间。
- `mipmap-anydpi/ic_launcher_*.xml` 为 6 个桌面入口各自的图标定义。
- `ic_launcher` 和 `ic_launcher_round` 的兼容图标均使用默认 E 款。

图标选择由 Android 保存对应桌面入口的启用状态，应用重新启动和常规升级后保留用户选择。
