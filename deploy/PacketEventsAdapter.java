package me.aymanisam.hungergames.handlers;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.protocol.entity.data.EntityData;
import com.github.retrooper.packetevents.protocol.entity.data.EntityDataTypes;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityMetadata;
import org.bukkit.entity.Player;
import java.util.List;

/** HG 1.9.1 must pass the list directly to the PacketEvents 2.x list overload. */
public final class PacketEventsAdapter implements PacketAdapter {
    public boolean isAvailable(){return true;}
    public void setGlowing(Player target,Player viewer,boolean glow){
        if(!viewer.isOnline()||!target.isOnline()||target.getWorld()!=viewer.getWorld())return;
        int bits=(target.getFireTicks()>0?1:0)|(target.isSneaking()?2:0)|(target.isSprinting()?8:0)|
            (target.isSwimming()?16:0)|(target.isInvisible()?32:0)|((glow||target.isGlowing())?64:0)|
            (target.isGliding()?128:0);
        List<EntityData<?>> metadata=List.of(new EntityData<Byte>(0,EntityDataTypes.BYTE,(byte)bits));
        var packet=new WrapperPlayServerEntityMetadata(target.getEntityId(),metadata);
        PacketEvents.getAPI().getPlayerManager().sendPacket(viewer,packet);
    }
}
