package org.gms.scripting.event;

import org.apache.commons.lang3.StringUtils;
import org.gms.client.Character;
import org.gms.client.Client;
import org.gms.constants.id.item.EqpId;
import org.gms.constants.string.ExtendType;
import org.gms.dao.entity.ExtendValueDO;
import org.gms.net.server.channel.handlers.ItemRewardHandler;
import org.gms.scripting.AbstractScriptManager;
import org.gms.server.ItemInformationProvider;
import org.gms.server.TimerManager;
import org.gms.server.maps.MapleMap;
import org.gms.service.ExtendDataService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import javax.script.Invocable;
import javax.script.ScriptEngine;
import java.awt.*;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.gms.client.inventory.InventoryType;

/**
 * 冰狼技术
 *
 * @author dwang
 * @version 1.0
 * @since 2026/9/18 17:23
 */
@Component
public class IceWolfService {
    private static final Logger logger = LoggerFactory.getLogger(IceWolfService.class);
    private static final ConcurrentMap<Client, ScheduledFuture<?>> itemvacTasks = new ConcurrentHashMap<>();
    private static ScheduledFuture<?> mobvacTask;
    private static ScheduledFuture<?> bagTask;
    private static Point position;
    private static MapleMap vacmap;
    private static long timeStart;
    private static long timeEnd;
    private static long mvTime;
    private static int MOBVIC_LIMIT_TIME = 30;
    private static int MOBVIC_LIMIT_NUM = 20;

    public void specialHandle(int itemId, Client c, boolean start) {
        switch (itemId) {
            case EqpId.ZENUMIST_S_CAPE_1102139:
                position = position == null ? c.getPlayer().getPosition() : position;
                vacmap = c.getPlayer().getMap();
                mobvacTask = this.runScript(mobvacTask, itemId, "BeiDouSpecial/achieve_mobvac.js", c, 510L, "全屏吸怪", start);
                break;
            case EqpId.ALCADNO_S_CAPE_1102140:
                this.startItemVac(c, start);
                break;
//            case 2022552:
//                NPCScriptManager.getInstance().start(c, 9900001, (Character)null);
//                break;
//            case 2022615:
//                bagTask = this.runScript(bagTask, itemId, "BeiDouSpecial/_organize.js", c, 30000L, "矿物/卷轴自动整理");
        }

        c.getAbstractPlayerInteraction().enableActions();
    }

    // 每个会话独立调度；旧连接离线不能取消其他玩家或新连接的任务。
    private void startItemVac(Client client, boolean start) {
        synchronized (itemvacTasks) {
            stopItemVac(client);
            Character player = client.getPlayer();
            if (player == null) return;
            if (!start) {
                player.dropMessage(0, "[全屏捡物]功能已关闭");
                return;
            }
            ScheduledFuture<?>[] owner = new ScheduledFuture<?>[1];
            ScheduledFuture<?> task = TimerManager.getInstance().register(() -> {
                if (itemvacTasks.get(client) != owner[0]) return;
                if (client.getPlayer() != player || !client.isLoggedIn()) {
                    stopItemVac(client, owner[0]);
                    return;
                }
                if (player.getMap() == null) return; // 切图期间跳过，不将正常过渡当成脚本异常。
                if (player.getInventory(InventoryType.EQUIPPED)
                        .findById(EqpId.ALCADNO_S_CAPE_1102140) == null) {
                    stopItemVac(client, owner[0]);
                    return;
                }
                try {
                    Invocable script = getScriptEngine("BeiDouSpecial/achieve_itemvac.js");
                    script.invokeFunction("start", player, ItemInformationProvider.getInstance());
                } catch (Exception exception) {
                    logger.error("全屏捡物异常: playerId: {} itemId: {}", player.getId(),
                            EqpId.ALCADNO_S_CAPE_1102140, exception);
                    stopItemVac(client, owner[0]);
                    if (client.getPlayer() == player && client.isLoggedIn()) {
                        player.dropMessage(0, "[全屏捡物]执行异常已停止，请重新穿戴披风；若仍异常请联系管理员。");
                    }
                }
            }, 500L);
            owner[0] = task;
            itemvacTasks.put(client, task);
            player.dropMessage(0, "[全屏捡物]功能已开启");
        }
    }

    private void stopItemVac(Client client, ScheduledFuture<?> expected) {
        synchronized (itemvacTasks) {
            if (expected != null && itemvacTasks.remove(client, expected)) expected.cancel(false);
        }
    }

    private void stopItemVac(Client client) {
        synchronized (itemvacTasks) {
            ScheduledFuture<?> task = itemvacTasks.remove(client);
            if (task != null) task.cancel(false);
        }
    }

    private ScheduledFuture runScript(ScheduledFuture sf, int itemId, String path, Client c, long time, String msg, boolean start) {
        if (!start) {
            this.dispose(itemId, c, c.getPlayer().getId());
            c.getPlayer().dropMessage(0, "[" + msg + "]功能已关闭");
            return null;
        } else if (sf != null) {
            this.dispose(itemId, c, c.getPlayer().getId());
            c.getPlayer().dropMessage(0, "[" + msg + "]功能已关闭");
            return null;
        } else {
            Character player = c.getPlayer();
            if (itemId == EqpId.ZENUMIST_S_CAPE_1102139) {
                c.getPlayer().dropMessage(0, "[" + msg + "]功能已开启，限制数量为：" + MOBVIC_LIMIT_NUM);
                timeStart = System.currentTimeMillis();
                if (!this.checkTime(c, player.getId())) {
                    c.getPlayer().dropMessage(1, MOBVIC_LIMIT_TIME + "分钟吸怪时限已过, 请明天再使用该功能~");
                    return null;
                } else {
                    return TimerManager.getInstance().register(() -> {
                        try {
                            Invocable invocable = this.getScriptEngine(path);
                            if (!c.isLoggedIn() || player.getMap() == null) {
                                throw new RuntimeException("检测到用户已离线或不在地图中, 吸怪停止~");
                            }

                            if (player.getMap().getId() != vacmap.getId() || player.getMap().getChannelServer().getId() != vacmap.getChannelServer().getId()) {
                                vacmap.resetMapObjects();
                                c.getPlayer().dropMessage(0, "检测到用户已更换地图, 吸怪功能已暂停~");
                                throw new RuntimeException("检测到用户已更换地图, 吸怪功能已暂停~");
                            }

                            mvTime = System.currentTimeMillis() - timeStart;
                            invocable.invokeFunction("start", new Object[]{c.getPlayer(), ItemInformationProvider.getInstance(), position});
                        } catch (Exception e) {
                            logger.error("任务异常: item: {}, player: {}, " , itemId ,  (player == null ? ",  用户为空" : player.getName()),  e);
                            this.dispose(itemId, c, player.getId());
                        }

                    }, time);
                }
            } else {
                c.getPlayer().dropMessage(0, "[" + msg + "]功能已开启");
                return TimerManager.getInstance().register(() -> {
                    try {
                        Invocable invocable = this.getScriptEngine(path);
                        invocable.invokeFunction("start", new Object[]{c.getPlayer(), ItemInformationProvider.getInstance()});
                    } catch (Exception e) {
                        logger.error("任务异常: itemId: {} path:{}" ,itemId , path, e);
                        this.dispose(itemId, c, player.getId());
                    }

                }, time);
            }
        }
    }

    private Invocable getScriptEngine(String path) {
        SpecialScriptManager scriptManager = new SpecialScriptManager();
        ScriptEngine scriptEngine = scriptManager.getInvocableScriptEngine(path);
        return (Invocable)scriptEngine;
    }
    private static class SpecialScriptManager extends AbstractScriptManager {
        public ScriptEngine getInvocableScriptEngine(String path) {
            return super.getInvocableScriptEngine(path);
        }
    }

    private void dispose(int itemId, Client c, Integer playerId) {
        switch (itemId) {
            case EqpId.ZENUMIST_S_CAPE_1102139:
                if (mobvacTask != null) {

                    this.checkTime(c, playerId);
                    mobvacTask.cancel(true);
                    position = null;
                    vacmap = null;
                    mobvacTask = null;
                }
                break;
            case EqpId.ALCADNO_S_CAPE_1102140:
                stopItemVac(c);
                break;
            case 2022615:
                bagTask.cancel(true);
                bagTask = null;
        }

    }

    private boolean checkTime(Client c, Integer playerId) {
        timeEnd = System.currentTimeMillis();
        ExtendValueDO extendValueDO = ExtendDataService.getExtendValue(String.valueOf(playerId), ExtendType.CHARACTER_EXTEND_DAILY.getType(), "mobvacLimit");
        String time = extendValueDO == null ? null : extendValueDO.getExtendValue();
        long diff = timeEnd - timeStart;
        mvTime = StringUtils.isBlank(time) ? diff : Long.parseLong(time) + diff;
        ExtendDataService.saveOrUpdateExtendValue(String.valueOf(playerId), ExtendType.CHARACTER_EXTEND_DAILY.getType(), "mobvacLimit", String.valueOf(mvTime));
        if (mvTime > (long)(MOBVIC_LIMIT_TIME * 60 * 1000)) {
            return false;
        } else {
            if (c.getPlayer() != null) {
                Character var10000 = c.getPlayer();
                long var10002 = mvTime / 1000L / 60L;
                var10000.dropMessage(0, "当前已吸怪" + var10002 + "分钟, 当天剩余可用时间为" + ((long) MOBVIC_LIMIT_TIME - mvTime / 1000L / 60L) + "分钟");
            }

            return true;
        }
    }

    public static int getMobvicLimitTime() {
        return MOBVIC_LIMIT_TIME;
    }

    public static int getMobvicLimitNum() {
        return MOBVIC_LIMIT_NUM;
    }
}
