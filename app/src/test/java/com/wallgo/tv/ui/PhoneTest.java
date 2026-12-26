package com.wallgo.tv.ui;

import com.wallgo.tv.game.*;
import com.wallgo.tv.rules.RuleSet;
import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;

public class PhoneTest {
    @Test public void boardAndActionsFitBothOrientations() {
        for (int[] dims : new int[][]{{320,560},{360,740},{800,360},{560,320},{560,560},{540,900},{900,540}}) {
            int w=dims[0],h=dims[1];
            TouchBoard b=new TouchBoard(w,h);
            assertTrue(b.size>=240 && b.panelY+207<=h && b.panelWidth>=230);
            assertTrue(b.panelX>=b.x+b.size || b.panelY>=b.y+b.size);
            assertEquals(-1,b.cell(b.x-1,b.y));
            assertEquals(-1,b.cell(b.x+b.size,b.y));
            for(int i=0;i<49;i++)
                assertEquals(i,b.cell(b.x+(i%7+.5f)*b.size/7,b.y+(i/7+.5f)*b.size/7));
        }
    }

    @Test public void destinationTapUsesActualClearBendAndUndo() {
        Game g=new Game(2,new RuleSet(),new Random(1){
            @Override public int nextInt(int bound){return 0;}
        });
        for(int c:new int[]{0,6,5,3}) assertTrue(g.place(0,c,Board.Shape.SQUARE));
        assertTrue(g.select(g.board.pieceAt(0,0)));
        assertArrayEquals(new Dir[]{Dir.DOWN,Dir.DOWN},TouchBoard.route(g,2,0));
        assertEquals(0,TouchBoard.route(g,1,1).length);
        g.undo();
        assertTrue(g.select(g.board.pieceAt(1,1)));
        // A1 is occupied. A2 to A3 is clear.
        assertEquals(0,TouchBoard.route(g,0,0).length);
        Dir[] bend=TouchBoard.route(g,2,0);
        assertEquals(2,bend.length);
        for(Dir d:bend) assertEquals(Game.StepResult.MOVED,g.step(d));
        assertTrue(g.undo());
        assertTrue(g.finishMove());
        assertTrue(g.build(g.openSides(g.active()).get(0)));
        assertFalse(g.lastMove().includes(2,0));
        assertTrue(g.lastMove().includes(1,1));
        assertTrue(g.lastMove().includes(1+bend[0].dr,1+bend[0].dc));
    }
}
