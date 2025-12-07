/*
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 * 
 * This program is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS
 * FOR A PARTICULAR PURPOSE. See the GNU General Public License for more
 * details.
 * 
 * You should have received a copy of the GNU General Public License along with
 * this program. If not, see <http://www.gnu.org/licenses/>.
 */
package net.sf.l2j.gameserver.instancemanager;

import java.util.Collection;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

import net.sf.l2j.Config;
import net.sf.l2j.gameserver.idfactory.IdFactory;
import net.sf.l2j.gameserver.model.L2World;
import net.sf.l2j.gameserver.model.actor.instance.L2BoatInstance;
import net.sf.l2j.gameserver.model.actor.instance.L2PcInstance;
import net.sf.l2j.gameserver.model.vehicle.VehiclePathPoint;
import net.sf.l2j.gameserver.network.serverpackets.L2GameServerPacket;
import net.sf.l2j.gameserver.templates.L2CharTemplate;
import net.sf.l2j.gameserver.templates.StatsSet;

public class BoatManager
{
    private final static Logger _log = Logger.getLogger(BoatManager.class.getName());

    public static final int TALKING_ISLAND = 1;
	public static final int GLUDIN_HARBOR = 2;
	public static final int RUNE_HARBOR = 3;
    
    private final Map<Integer, L2BoatInstance> _boats = new ConcurrentHashMap<>();
    private boolean[] _docksBusy = new boolean[]
    {
        false,
        false,
        false
    };
    
    public static final BoatManager getInstance()
    {
        return SingletonHolder._instance;
    }

    private BoatManager()
    {
        if (Config.ALLOW_BOAT)
        {
            _log.info("Initializing BoatManager");
            load();
        }
    }

    private final void load()
    {

    }
    
    private L2BoatInstance createBoat(int boatId, int x, int y, int z, int heading)
    {
        StatsSet npcDat = new StatsSet();
        npcDat.set("npcId", boatId);
        npcDat.set("level", 0);
        npcDat.set("jClass", "boat");
        
        npcDat.set("baseSTR", 0);
        npcDat.set("baseCON", 0);
        npcDat.set("baseDEX", 0);
        npcDat.set("baseINT", 0);
        npcDat.set("baseWIT", 0);
        npcDat.set("baseMEN", 0);
        
        npcDat.set("baseShldDef", 0);
        npcDat.set("baseShldRate", 0);
        npcDat.set("baseAccCombat", 38);
        npcDat.set("baseEvasRate", 38);
        npcDat.set("baseCritRate", 38);
        
        npcDat.set("collision_radius", 0);
        npcDat.set("collision_height", 0);
        npcDat.set("sex", "male");
        npcDat.set("type", "");
        npcDat.set("baseAtkRange", 0);
        npcDat.set("baseMpMax", 0);
        npcDat.set("baseCpMax", 0);
        npcDat.set("rewardExp", 0);
        npcDat.set("rewardSp", 0);
        npcDat.set("basePAtk", 0);
        npcDat.set("baseMAtk", 0);
        npcDat.set("basePAtkSpd", 0);
        npcDat.set("aggroRange", 0);
        npcDat.set("baseMAtkSpd", 0);
        npcDat.set("rhand", 0);
        npcDat.set("lhand", 0);
        npcDat.set("armor", 0);
        npcDat.set("baseWalkSpd", 0);
        npcDat.set("baseRunSpd", 0);
        npcDat.set("baseHpMax", 50000);
        npcDat.set("baseHpReg", 3.e-3f);
        npcDat.set("baseMpReg", 3.e-3f);
        npcDat.set("basePDef", 100);
        npcDat.set("baseMDef", 100);
        L2CharTemplate template = new L2CharTemplate(npcDat);
        L2BoatInstance boat = new L2BoatInstance(IdFactory.getInstance().getNextId(), template);
        boat.setHeading(heading);
        boat.setXYZInvisible(x, y, z);
        boat.spawnMe();

        _boats.put(boat.getObjectId(), boat);
        return boat;
    }
    
    /**
     * @param boatId
     * @return
     */
    public L2BoatInstance getBoat(int boatId)
    {
        return _boats.get(boatId);
    }

    /**
	 * Check if the dock is busy.
	 * @param index Dock index
	 * @return True if dock is locked
	 */
	public boolean isDockBusy(int index)
	{
        if (index > -1 && index < _docksBusy.length)
        {
            return _docksBusy[index];
        }

        _log.warning(getClass().getSimpleName() + ": Invalid dock index (" + index + ")");
		return false;
	}

    /**
	 * Lock/unlock dock so only one ship can be docked
	 * @param index Dock index
	 * @param value True if dock is busy
	 */
	public void dockShip(int index, boolean value)
	{
		if (index > -1 && index < _docksBusy.length)
        {
            _docksBusy[index] = value;
        }
        else
        {
            _log.warning(getClass().getSimpleName() + ": Cannot dock ship to invalid index (" + index + ")");
        }
	}
    
    /**
     * Broadcasts a packet in both path points.
     * @param point1
     * @param point2
     * @param packet
     */
    public void broadcastPacket(VehiclePathPoint point1, VehiclePathPoint point2, L2GameServerPacket packet)
    {
        broadcastPackets(point1, point2, packet);
    }
    
    /**
     * Broadcasts several packets in both path points.
     * @param point1
     * @param point2
     * @param packets
     */
    public void broadcastPackets(VehiclePathPoint point1, VehiclePathPoint point2, L2GameServerPacket... packets)
    {
        final Collection<L2PcInstance> players = L2World.getInstance().getAllPlayers();
        
        for (L2PcInstance player : players)
        {
            if (player == null)
                continue;
            
            double dx = (double) player.getX() - point1.getX();
            double dy = (double) player.getY() - point1.getY();
            boolean isInsideRadius;
            
            if (Math.sqrt(dx * dx + dy * dy) < Config.BOAT_BROADCAST_RADIUS)
            {
                isInsideRadius = true;
            }
            else
            {
                dx = (double) player.getX() - point2.getX();
                dy = (double) player.getY() - point2.getY();
                isInsideRadius = Math.sqrt(dx * dx + dy * dy) < Config.BOAT_BROADCAST_RADIUS;
            }
            
            if (isInsideRadius)
            {
                for (L2GameServerPacket p : packets)
                {
                    player.sendPacket(p);
                }
            }
        }
    }
    
    private static class SingletonHolder
    {
        protected static final BoatManager _instance = new BoatManager();
    }
}