package server.maps;

import org.junit.jupiter.api.Test;

import java.awt.Point;
import java.awt.Rectangle;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MapleMapTypedLookupTest {
    @Test
    void typedLookupsReturnMatchingObjectsWithoutPromisingAnOrder() {
        MapleMap map = new MapleMap(1, 0, 1, 1, 1);
        MapObject npc = mapObject(MapObjectType.NPC, new Point(1, 1));
        MapObject monster = mapObject(MapObjectType.MONSTER, new Point(2, 2));
        map.addMapObject(npc);
        map.addMapObject(monster);

        assertEquals(Set.of(npc, monster), new HashSet<>(
                map.getMapObjectsInRange(new Point(0, 0), 25, List.of(MapObjectType.NPC, MapObjectType.MONSTER))));
        assertEquals(Set.of(npc, monster), new HashSet<>(
                map.getMapObjectsInBox(new Rectangle(0, 0, 5, 5), List.of(MapObjectType.NPC, MapObjectType.MONSTER))));
    }

    private static MapObject mapObject(MapObjectType type, Point position) {
        MapObject object = mock(MapObject.class);
        when(object.getType()).thenReturn(type);
        when(object.getPosition()).thenReturn(position);
        return object;
    }
}
