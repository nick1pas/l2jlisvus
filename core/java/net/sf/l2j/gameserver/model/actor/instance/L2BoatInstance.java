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
package net.sf.l2j.gameserver.model.actor.instance;

import java.util.Collection;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Future;
import java.util.logging.Level;

import net.sf.l2j.gameserver.GameTimeController;
import net.sf.l2j.gameserver.ThreadPoolManager;
import net.sf.l2j.gameserver.ai.CtrlIntention;
import net.sf.l2j.gameserver.ai.L2BoatAI;
import net.sf.l2j.gameserver.datatables.MapRegionTable;
import net.sf.l2j.gameserver.model.L2Character;
import net.sf.l2j.gameserver.model.L2ItemInstance;
import net.sf.l2j.gameserver.model.L2World;
import net.sf.l2j.gameserver.model.L2WorldRegion;
import net.sf.l2j.gameserver.model.Location;
import net.sf.l2j.gameserver.model.actor.knownlist.BoatKnownList;
import net.sf.l2j.gameserver.model.actor.stat.BoatStat;
import net.sf.l2j.gameserver.model.vehicle.VehiclePathPoint;
import net.sf.l2j.gameserver.network.serverpackets.InventoryUpdate;
import net.sf.l2j.gameserver.network.serverpackets.SystemMessage;
import net.sf.l2j.gameserver.network.serverpackets.VehicleDeparture;
import net.sf.l2j.gameserver.network.serverpackets.VehicleInfo;
import net.sf.l2j.gameserver.network.serverpackets.VehicleStarted;
import net.sf.l2j.gameserver.templates.L2CharTemplate;
import net.sf.l2j.gameserver.templates.L2Item;
import net.sf.l2j.gameserver.templates.L2Weapon;
import net.sf.l2j.gameserver.util.Util;

/**
 * @author Maktakien
 */
public class L2BoatInstance extends L2Character
{
    private final Set<L2PcInstance> _passengers = ConcurrentHashMap.newKeySet();

    private VehiclePathPoint[] _currentPath;
    private int _runState = 0;
    private Runnable _captain;
    private Future<?> _cycleTask;
    
    public class BoatAIAccessor extends L2Character.AIAccessor
    {
        @Override
        public void detachAI()
        {
        }
    }
    
    public L2BoatInstance(int objectId, L2CharTemplate template)
    {
        super(objectId, template);
        getKnownList();
        getStat();
        setAI(initAI());
    }
    
    @Override
    public L2BoatAI initAI()
    {
        return new L2BoatAI(new BoatAIAccessor());
    }
    
    @Override
    public final BoatKnownList getKnownList()
    {
        if (super.getKnownList() == null || !(super.getKnownList() instanceof BoatKnownList))
            setKnownList(new BoatKnownList(this));
        return (BoatKnownList) super.getKnownList();
    }
    
    @Override
    public final BoatStat getStat()
    {
        if (super.getStat() == null || !(super.getStat() instanceof BoatStat))
            setStat(new BoatStat(this));
        return (BoatStat) super.getStat();
    }
    
    private boolean addPassenger(L2PcInstance player)
    {
        if (player == null || _passengers.contains(player))
        {
            return false;
        }
        
        // Already in other boat
        if (player.getBoat() != null && player.getBoat() != this)
        {
            return false;
        }
        
        return _passengers.add(player);
    }
    
    public void payForRide(int itemId, int count, int oustX, int oustY, int oustZ)
    {
        final Collection<L2PcInstance> passengers = getKnownList().getKnownPlayersInRadius(1000);
        if (passengers != null && !passengers.isEmpty())
        {
            L2ItemInstance ticket;
            InventoryUpdate iu;
            
            for (L2PcInstance player : passengers)
            {
                if (player == null)
                    continue;
                
                if (player.isInBoat() && player.getBoat() == this)
                {
                    if (itemId > 0)
                    {
                        ticket = player.getInventory().getItemByItemId(itemId);
                        if (ticket == null || player.getInventory().destroyItem("Boat", ticket, count, player, this) == null)
                        {
                            player.sendPacket(new SystemMessage(SystemMessage.NOT_CORRECT_BOAT_TICKET));
                            player.teleToLocation(oustX, oustY, oustZ, true);
                            continue;
                        }
                        iu = new InventoryUpdate();
                        iu.addModifiedItem(ticket);
                        player.sendPacket(iu);
                    }
                    addPassenger(player);
                }
            }
        }
    }
    
    public void setCaptain(Runnable r)
    {
        _captain = r;
    }
    
    public void scheduleCycle(long delay)
    {
        if (_captain != null)
        {
            _cycleTask = ThreadPoolManager.getInstance().scheduleGeneral(_captain, delay);
        }
    }
    
    public void executePath(VehiclePathPoint[] path)
    {
        _runState = 0;
        _currentPath = path;
        
        if (_currentPath != null && _currentPath.length > 0)
        {
            final VehiclePathPoint point = _currentPath[0];
            if (point.getMoveSpeed() > 0)
            {
                getStat().setMoveSpeed(point.getMoveSpeed());
            }
            
            if (point.getRotationSpeed() > 0)
            {
                getStat().setRotationSpeed(point.getRotationSpeed());
            }
            
            getAI().setIntention(CtrlIntention.AI_INTENTION_MOVE_TO, new Location(point.getX(), point.getY(), point.getZ(), 0));
            return;
        }
        getAI().setIntention(CtrlIntention.AI_INTENTION_ACTIVE);
    }
    
    public void removePassenger(L2PcInstance player)
    {
        if (_passengers.contains(player))
        {
            _passengers.remove(player);
        }
        
        oustPlayer(player);
    }
    
    private void oustPlayer(L2PcInstance player)
    {
        Location loc = MapRegionTable.getInstance().getTeleToLocation(this, MapRegionTable.TeleportWhereType.Town);
        
        player.setBoat(null);
        player.setInBoatPosition(null);
        
        if (player.isOnline())
        {
            player.teleToLocation(loc.getX(), loc.getY(), loc.getZ());
        }
        else
        {
            player.setXYZInvisible(loc.getX(), loc.getY(), loc.getZ()); // disconnects handling
        }
    }
    
    @Override
    public boolean moveToNextRoutePoint()
    {
        setMoveData(null);
        
        if (_currentPath != null)
        {
            _runState++;
            
            if (_runState < _currentPath.length)
            {
                final VehiclePathPoint point = _currentPath[_runState];
                if (!isMovementDisabled())
                {
                    if (point.getMoveSpeed() > 0)
                    {
                        getStat().setMoveSpeed(point.getMoveSpeed());
                        
                        if (point.getRotationSpeed() > 0)
                        {
                            getStat().setRotationSpeed(point.getRotationSpeed());
                        }
                        
                        MoveData m = new MoveData();
                        m.disregardingGeodata = false;
                        m.onGeodataPathIndex = -1;
                        m._xDestination = point.getX();
                        m._yDestination = point.getY();
                        m._zDestination = point.getZ();
                        m._heading = 0;
                        
                        final double dx = point.getX() - getX();
                        final double dy = point.getY() - getY();
                        final double distance = Math.sqrt((dx * dx) + (dy * dy));
                        if (distance > 1)
                            setHeading(Util.calculateHeadingFrom(getX(), getY(), point.getX(), point.getY()));
                        
                        m._moveStartTime = GameTimeController.getInstance().getGameTicks();
                        setMoveData(m);
                        
                        GameTimeController.getInstance().registerMovingObject(this);
                        
                        broadcastPacket(new VehicleDeparture(this));
                        return true;
                    }
                    
                    // Otherwise, teleport boat if it has no move speed for that point
                    setHeading(point.getRotationSpeed());
                    teleToLocation(point, false);
                }
            }
            else
            {
                _currentPath = null;
            }
        }
        
        scheduleCycle(10);
        return false;
    }
    
    @Override
    public boolean updatePosition()
    {
        final boolean result = super.updatePosition();
        if (!_passengers.isEmpty())
        {
            for (L2PcInstance player : _passengers)
            {
                if (player != null && player.getBoat() == this)
                {
                    player.setXYZ(getX(), getY(), getZ());
                    player.revalidateZone(false);
                }
            }
        }
        return result;
    }
    
    @Override
    public void teleToLocation(int x, int y, int z, boolean allowRandomOffset, TeleportType tpType)
    {
        if (isMoving())
        {
            stopMove(null);
        }
        
        setIsTeleporting(true);
        
        getAI().setIntention(CtrlIntention.AI_INTENTION_ACTIVE);
        
        for (L2PcInstance player : _passengers)
        {
            if (player != null)
            {
                player.teleToLocation(x, y, z, allowRandomOffset, tpType);
            }
        }
        
        decayMe();
        setXYZ(x, y, z);
        
        onTeleported();
        revalidateZone(true);
    }
    
    @Override
    public void stopMove(Location loc)
    {
        setMoveData(null);
        if (loc != null)
        {
            setXYZ(loc.getX(), loc.getY(), loc.getZ());
            setHeading(loc.getHeading());
            revalidateZone(true);
        }
        
        broadcastPacket(new VehicleStarted(getObjectId(), 0));
        broadcastPacket(new VehicleInfo(this));
    }
    
    @Override
    public void deleteMe()
    {
        _captain = null;
        
        if (_cycleTask != null)
        {
            try
            {
                _cycleTask.cancel(true);
            }
            catch (Exception e)
            {
                _log.log(Level.SEVERE, "deletedMe()", e);
            }
            _cycleTask = null;
        }
        
        try
        {
            if (isMoving())
            {
                stopMove(null);
            }
        }
        catch (Exception e)
        {
            _log.log(Level.SEVERE, "deletedMe()", e);
        }
        
        try
        {
            for (L2PcInstance player : _passengers)
            {
                oustPlayer(player);
            }
            _passengers.clear();
        }
        catch (Exception e)
        {
            _log.log(Level.SEVERE, "deletedMe()", e);
        }
        
        final L2WorldRegion oldRegion = getWorldRegion();
        
        try
        {
            decayMe();
        }
        catch (Exception e)
        {
            _log.log(Level.SEVERE, "deletedMe()", e);
        }
        
        if (oldRegion != null)
        {
            oldRegion.removeFromZones(this);
        }
        
        try
        {
            getKnownList().removeAllKnownObjects();
        }
        catch (Exception e)
        {
            _log.log(Level.SEVERE, "deletedMe()", e);
        }
        
        // Remove L2Object object from _allObjects of L2World
        L2World.getInstance().removeObject(this);
        
        super.deleteMe();
    }
    
    /*
     * (non-Javadoc)
     * 
     * @see net.sf.l2j.gameserver.model.L2Character#updateAbnormalEffect()
     */
    @Override
    public void updateAbnormalEffect()
    {
    }
    
    /*
     * (non-Javadoc)
     * 
     * @see net.sf.l2j.gameserver.model.L2Character#getActiveWeaponInstance()
     */
    @Override
    public L2ItemInstance getActiveWeaponInstance()
    {
        return null;
    }
    
    /*
     * (non-Javadoc)
     * 
     * @see net.sf.l2j.gameserver.model.L2Character#getActiveWeaponItem()
     */
    @Override
    public L2Weapon getActiveWeaponItem()
    {
        return null;
    }
    
    /*
     * (non-Javadoc)
     * 
     * @see net.sf.l2j.gameserver.model.L2Character#getSecondaryWeaponInstance()
     */
    @Override
    public L2ItemInstance getSecondaryWeaponInstance()
    {
        return null;
    }
    
    /*
     * (non-Javadoc)
     * 
     * @see net.sf.l2j.gameserver.model.L2Character#getSecondaryWeaponItem()
     */
    @Override
    public L2Item getSecondaryWeaponItem()
    {
        return null;
    }
    
    /*
     * (non-Javadoc)
     * 
     * @see net.sf.l2j.gameserver.model.L2Character#getLevel()
     */
    @Override
    public int getLevel()
    {
        return 0;
    }
    
    /*
     * (non-Javadoc)
     * 
     * @see net.sf.l2j.gameserver.model.L2Object#isAutoAttackable(net.sf.l2j.gameserver.model.L2Character)
     */
    @Override
    public boolean isAutoAttackable(L2Character attacker)
    {
        return false;
    }
    
    @Override
    public void sendInfo(L2PcInstance activeChar)
    {
        activeChar.sendPacket(new VehicleInfo(this));
        if (isMoving())
        {
            activeChar.sendPacket(new VehicleDeparture(this));
        }
    }
}