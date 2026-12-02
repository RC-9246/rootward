# 在手机离线时按插座功率结束充电

这份 Home Assistant 自动化适合固定在床头或工作台的充电器。手机离线时，家庭控制器仍可观察插座功率。插座先报告高功率，再连续一段时间处于低功率，自动化就请求关闭开关。功率来自墙插，手机的实际电量百分比仍应在手机上查看。较低的墙端功率也可能由温控、手机负载或充电器自身行为造成。

## 安装与设置

1. 准备持续运行的 Home Assistant Core 2024.11.3 或更高版本，以及充电器独占的插座。它需要提供一个可关闭的 `switch` 实体和同一插座的 `sensor` 功率实体，单位为 W。Home Assistant 必须在手机断网时仍能收到该传感器的定期报告并控制开关。
2. 从「设置 → 自动化与场景 → 蓝图 → 导入蓝图」导入下面的公开文件，也可以在配置目录的 `blueprints/automation/rootward/` 放入 YAML、重新加载自动化，再从蓝图创建一条自动化。[导入归根蓝图](https://my.home-assistant.io/redirect/blueprint_import/?blueprint_url=https%3A%2F%2Fgithub.com%2FRC-9246%2Frootward%2Fblob%2Fmain%2Fshizuku%2Fhome-assistant%2Flow-power-cutoff.yaml) · [蓝图 YAML](low-power-cutoff.yaml) · [Home Assistant 蓝图说明](https://www.home-assistant.io/docs/automation/using_blueprints/)
3. 分别选择插座和功率实体。先从插座历史查看同一手机在稳定充电和接近目标时的实际瓦数，据此选高、低两个阈值和低功率保持时间。默认值为 6 W、2 W、10 分钟。高阈值须大于低阈值。
4. 启用后观察一轮，在自动化的「追踪」页对照功率曲线和开关历史。低功率阶段要持续到计时结束，并且最近半个保持窗口（最长 90 秒）内有新功率上报。只在功率变化时上报的设备可能达不到该条件。[查看自动化追踪](https://www.home-assistant.io/docs/automation/troubleshooting/)

## 开关如何恢复

这个蓝图只有关闭插座的动作。插座关断后，由使用者或另行配置的控制器决定何时再通电。归根手机 App 的插座联动只会自动恢复自己已确认关掉的插座。因此，蓝图触发后，请在 Home Assistant 中手动恢复或另设适合该插座的复电规则。

低功率期间回升会重新计时。断开插座、传感器读数失效、重启或重新加载自动化会打断原计时。重新启动后，自动化需要再次观察到有效的高功率，才开始判断下一轮低功率。关掉电源期间家庭控制器仍需独立供电。
