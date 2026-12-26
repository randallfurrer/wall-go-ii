package com.wallgo.tv.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;

import com.wallgo.tv.game.AiTurn;
import com.wallgo.tv.game.Computer;
import com.wallgo.tv.game.Board;
import com.wallgo.tv.game.Board.Shape;
import com.wallgo.tv.game.Dir;
import com.wallgo.tv.game.Game;
import com.wallgo.tv.game.Score;
import com.wallgo.tv.input.Button;
import com.wallgo.tv.input.RemoteInput;
import com.wallgo.tv.rules.Rule;
import com.wallgo.tv.rules.RuleSet;
import com.wallgo.tv.ui.TurnFeedback.Cue;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.List;
import java.util.Random;

/** Shared game controller with separate TV and touch layouts. */
public final class GameView extends View {
    enum Screen {
        HOME, DIFFICULTY, RULES, HELP, DOCUMENT, GAME, PAUSE, RESULT, CONFIRM;

        static Screen pauseTarget(Button button, int selection) {
            if (button == Button.BACK) return HOME;
            if (button == Button.MENU) return GAME;
            if (button != Button.OK) return PAUSE;
            return selection == 0 ? GAME : CONFIRM;
        }

        static boolean hasLiveMatch(Game match) {
            return match != null && match.phase() != Game.Phase.OVER;
        }
    }

    /** Only an explicit destructive menu choice can discard a live match. */
    static final class Confirmation {
        final Screen origin;
        final int selection;
        final Runnable discard;

        Confirmation(Screen origin, int selection, Runnable discard) {
            this.origin = origin;
            this.selection = selection;
            this.discard = discard;
        }

        void resolve(Button button, int focus, Runnable cancel) {
            if (button == Button.OK && focus == 1) discard.run();
            else if (button == Button.BACK || button == Button.OK) cancel.run();
        }
    }

    private Confirmation confirmation;

    private static final int W = 1920;
    private static final int H = 1080;
    // Board geometry. TVs can crop the edges, so everything stays inside a 5% margin.
    private static final int CELL = 108;
    private static final int GAP = 18;
    private static final int PITCH = CELL + GAP;
    private static final int BOARD = Board.SIZE * PITCH + GAP;
    private static final int BX = 140;
    private static final int BY = (H - BOARD) / 2;
    private static final int PX = 1100;
    private static final int PR = 1816;

    private static final String[] HOME = {
            "2 players", "3 players", "4 players (fan rules)", "Play against AI", "Rules and settings", "How to play",
            "Privacy and storage", "Project notes"};
    private static final int PRIVACY = HOME.length - 2;
    private InfoDocument document;
    private int documentFocus;
    private static final String[] HOME_WITH_MATCH = java.util.Arrays.copyOf(HOME, HOME.length + 1);
    static { HOME_WITH_MATCH[HOME.length] = "Resume match"; }
    private static final String[] PAUSE = {"Resume", "Restart", "Quit to menu"};
    private static final String[] RESULT = {"Play again", "Main menu"};
    private static final String[] HELP = {
            "Move a square one or two spaces straight. Move a round one space, then stop or turn 90 degrees for one more. Either clear bend works.",
            "Avoid pieces, walls and the board edge. With 3 or 4 players, each player may break one wall per game by stepping through it.",
            "Build on a free side of the piece you moved. Time out and the game completes your move with a random wall.",
            "No move? Skip without building. Play ends when all rivals are separated or nobody can move.",
            "Count only areas occupied by one player. Most squares wins. Largest area breaks a tie, then it's a draw."};

    private Shape placing;
    private boolean choosingShape;

    private Computer.Level difficulty;
    private ExecutorService worker;
    private AiTurn pendingAi;
    private long aiStarted;

    private final GameSounds sounds = new GameSounds(this);
    private TurnFeedback feedback;
    private final Art art;
    private final RulePrefs prefs;
    private final RuleSet rules;
    private final Random random = new Random();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF rect = new RectF();
    private final Typeface bold = Typeface.create("sans-serif", Typeface.BOLD);
    private final Typeface regular = Typeface.create("sans-serif", Typeface.NORMAL);

    private Screen screen = Screen.HOME;
    private int focus;
    private Game game;
    private Score score;
    private int cursorRow = Board.SIZE / 2;
    private int cursorCol = Board.SIZE / 2;
    private Board.Piece hovered;
    private Dir wallSide;
    /** Direction of the wall waiting for a second press before it is broken. */
    private Dir breakSide;
    private String notice = "";
    private int shownTurn;
    private long clockLeft;
    private long clockSeen;
    private float[][] drawnAt = new float[0][];

    public GameView(Context context) {
        super(context);
        art = new Art(getResources());
        prefs = new RulePrefs(context);
        rules = prefs.load();
        setFocusable(true);
        setFocusableInTouchMode(true);
    }

    /** Called when the app leaves the screen, so the turn clock does not run unseen. */
    public void pauseGame() {
        sounds.cancelPending();
        if (screen == Screen.GAME) open(Screen.PAUSE);
    }

    // ---- Input ----

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        Button button = RemoteInput.map(keyCode);
        if (button == null) return super.onKeyDown(keyCode, event);
        // Let the system close the app from the main menu.
        if (button == Button.BACK && screen == Screen.HOME) return super.onKeyDown(keyCode, event);
        boolean arrow = button.ordinal() < 4;
        boolean oneAtATime = !arrow || (screen == Screen.GAME && game.phase() != Game.Phase.PLACE);
        if (event.getRepeatCount() == 0 || !oneAtATime) press(button);
        invalidate();
        return true;
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        Button button = RemoteInput.map(keyCode);
        if (button == null || button == Button.BACK) return super.onKeyUp(keyCode, event);
        return true;
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        sounds.load();
    }

    @Override protected void onDetachedFromWindow() {
        sounds.release();
        pauseGame();
        stopWorker();
        super.onDetachedFromWindow();
    }

    private void stopWorker() {
        if (worker != null) worker.shutdownNow();
        worker = null;
    }

    private boolean aiPlaying() {
        return difficulty != null && game.current() == 1 && game.phase() != Game.Phase.OVER;
    }

    private String playerName(int p) {
        if (difficulty == null) return "Player " + (p + 1);
        return p == 0 ? "You" : "AI";
    }

    private void scheduleAi() {
        if (screen != Screen.GAME || !aiPlaying() || pendingAi != null) return;
        if (worker == null) worker = Executors.newSingleThreadExecutor();
        aiStarted = SystemClock.elapsedRealtime();
        long available = clockRuns() ? clockLeft : Long.MAX_VALUE;
        pendingAi = new AiTurn(game, difficulty, random.nextLong(), worker, available);
        postDelayed(pollAi, 40);
    }

    private final Runnable pollAi = new Runnable() {
        @Override public void run() {
            if (pendingAi == null || screen != Screen.GAME) return;
            if (!pendingAi.poll(SystemClock.elapsedRealtime() - aiStarted)) {
                postDelayed(this, 40);
                return;
            }
            notice = "AI  /  " + pendingAi.played().describe();
            pendingAi = null;
            if (game.phase() == Game.Phase.PLACE) beginPlacement();
            afterChange();
            invalidate();
        }
    };

    private void cancelAi() {
        removeCallbacks(pollAi);
        if (pendingAi != null) pendingAi.cancel();
        pendingAi = null;
    }

    private void open(Screen next) {
        if (next == Screen.HOME || next == Screen.PAUSE) sounds.cancelPending();
        cancelAi();
        if (next == Screen.HOME || next == Screen.RESULT) stopWorker();
        if (mobile != null) mobile.reset();
        if (backListener != null && (screen == Screen.HOME) != (next == Screen.HOME))
            backListener.active(next != Screen.HOME);
        screen = next;
        focus = 0;
        clockSeen = SystemClock.elapsedRealtime();
        scheduleAi();
        invalidate();
    }

    private void press(Button b) {
        Screen before = screen;
        switch (screen) {
            case HOME: pressHome(b); break;
            case DIFFICULTY:
                moveFocus(b, Computer.Level.values().length);
                if (b == Button.BACK) {
                    open(Screen.HOME);
                    focus = 3;
                } else if (b == Button.OK) {
                    Computer.Level level = Computer.Level.values()[focus];
                    requestStart(2, level);
                }
                break;
            case RULES: pressRules(b); break;
            case HELP:
                if (b == Button.OK || b == Button.BACK) {
                    open(Screen.HOME);
                    focus = 5;
                }
                break;
            case DOCUMENT:
                if (b == Button.BACK) {
                    open(Screen.HOME);
                    focus = documentFocus;
                    document = null;
                } else if (document.navigate(b)) sounds.play(Cue.NAVIGATE, 0);
                break;
            case GAME: pressGame(b); break;
            case PAUSE: pressPause(b); break;
            case CONFIRM:
                moveFocus(b, 2);
                Confirmation pending = confirmation;
                pending.resolve(b, focus, () -> {
                    open(pending.origin);
                    focus = pending.selection;
                });
                if (screen != Screen.CONFIRM) confirmation = null;
                break;
            default: pressResult(b);
        }
        // Only remote-driven transitions. Automatic pauses and results have no menu click.
        if (before != screen && screen != Screen.RESULT) {
            sounds.play(b == Button.BACK ? Cue.CANCEL : Cue.CONFIRM, 0);
        }
    }

    private void moveFocus(Button b, int count) {
        int previous = focus;
        if (b == Button.UP) focus = (focus + count - 1) % count;
        if (b == Button.DOWN) focus = (focus + 1) % count;
        if (focus != previous) sounds.play(Cue.NAVIGATE, 0);
    }

    private String[] homeItems() {
        return Screen.hasLiveMatch(game) ? HOME_WITH_MATCH : HOME;
    }

    private void pressHome(Button b) {
        moveFocus(b, homeItems().length);
        if (b != Button.OK) return;
        if (focus == HOME.length) {
            open(Screen.GAME);
        } else if (focus < 3) {
            requestStart(focus + 2, null);
        } else if (focus == 3) {
            open(Screen.DIFFICULTY);
            focus = difficulty == null ? 2 : difficulty.ordinal();
        } else if (focus >= PRIVACY) {
            documentFocus = focus;
            String asset = focus == PRIVACY ? "privacy.tsv" : "project.tsv";
            try {
                document = new InfoDocument(getContext().getAssets().open(asset), (line, heading) -> {
                    paint.setTypeface(heading ? bold : regular);
                    paint.setTextSize(heading ? InfoDocument.HEAD : InfoDocument.BODY);
                    return paint.measureText(line);
                });
            } catch (IOException e) {
                throw new IllegalStateException("Missing packaged document " + asset, e);
            }
            open(Screen.DOCUMENT);
        } else open(focus == 4 ? Screen.RULES : Screen.HELP);
    }

    private void pressRules(Button b) {
        Rule[] all = Rule.values();
        moveFocus(b, all.length + 1);
        if (b == Button.BACK) {
            open(Screen.HOME);
            focus = 4;
            return;
        }
        int timer = rules.get(Rule.TIMER);
        if (focus == all.length) {
            if (b == Button.OK) rules.reset();
        } else if (b == Button.LEFT) {
            rules.cycle(all[focus], -1);
        } else if (b == Button.RIGHT || b == Button.OK) {
            rules.cycle(all[focus], 1);
        }
        if (timer != rules.get(Rule.TIMER)) {
            sounds.play(b == Button.OK ? Cue.CONFIRM : Cue.NAVIGATE, 0);
        }
        prefs.save(rules);
    }

    private void pressPause(Button b) {
        moveFocus(b, PAUSE.length);
        switch (Screen.pauseTarget(b, focus)) {
            case HOME:
                // Back never discards a match or gates the system Back path.
                open(Screen.HOME);
                focus = HOME.length;
                break;
            case GAME:
                open(Screen.GAME);
                break;
            case CONFIRM:
                if (focus == 1) requestStart(game.players, difficulty);
                else confirmDiscard(() -> {
                    game = null;
                    open(Screen.HOME);
                });
                break;
            default:
        }
    }

    private void requestStart(int players, Computer.Level level) {
        Runnable begin = () -> {
            difficulty = level;
            start(players);
        };
        if (Screen.hasLiveMatch(game)) confirmDiscard(begin);
        else begin.run();
    }

    private void confirmDiscard(Runnable action) {
        confirmation = new Confirmation(screen, focus, action);
        open(Screen.CONFIRM); // focus 0 keeps the current match
    }

    private void pressResult(Button b) {
        moveFocus(b, RESULT.length);
        if (b == Button.BACK) open(Screen.HOME);
        if (b != Button.OK) return;
        if (focus == 0) start(game.players);
        else open(Screen.HOME);
    }

    private void start(int players) {
        sounds.cancelPending();
        game = new Game(players, rules, random);
        feedback = new TurnFeedback(game, sounds);
        score = game.score();
        drawnAt = new float[0][];
        cursorRow = cursorCol = Board.SIZE / 2;
        hovered = null;
        wallSide = null;
        breakSide = null;
        shownTurn = 0;
        beginPlacement();
        notice = players == 2 ? playerName(game.current()) + " won the coin flip." : "";
        open(Screen.GAME);
    }

    private void beginPlacement() {
        placing = game.canPlace(Shape.SQUARE) ? Shape.SQUARE : Shape.ROUND;
        choosingShape = game.canPlace(Shape.SQUARE) && game.canPlace(Shape.ROUND);
    }

    private void pressGame(Button b) {
        int turn = game.turn();
        tick();
        if (screen != Screen.GAME || game.turn() != turn) return;
        if (b == Button.MENU || (aiPlaying() && b == Button.BACK)) {
            open(Screen.PAUSE);
            return;
        }
        if (aiPlaying()) return;
        Dir d = b.ordinal() < 4 ? Dir.values()[b.ordinal()] : null;
        boolean confirmingBreak = breakSide != null;
        Dir pending = breakSide;
        breakSide = null;
        if (b != Button.BACK || game.phase() == Game.Phase.MOVE) notice = "";
        switch (game.phase()) {
            case PLACE:
                if (choosingShape) {
                    if (d != null) {
                        placing = placing == Shape.SQUARE ? Shape.ROUND : Shape.SQUARE;
                        sounds.play(Cue.NAVIGATE, 0);
                    } else if (b == Button.OK) {
                        choosingShape = false;
                        sounds.play(Cue.CONFIRM, 0);
                    } else open(Screen.PAUSE);
                } else if (d != null && Board.inside(cursorRow + d.dr, cursorCol + d.dc)) {
                    cursorRow += d.dr;
                    cursorCol += d.dc;
                    sounds.play(Cue.NAVIGATE, 0);
                } else if (b == Button.OK) {
                    if (!game.place(cursorRow, cursorCol, placing)) notice = "That square is taken.";
                    else if (game.phase() == Game.Phase.PLACE) beginPlacement();
                } else if (b == Button.BACK) {
                    if (game.canPlace(Shape.SQUARE) && game.canPlace(Shape.ROUND)) {
                        choosingShape = true;
                        sounds.play(Cue.CANCEL, 0);
                    } else open(Screen.PAUSE);
                }
                break;
            case SELECT:
                if (d != null) hover(d);
                else if (b == Button.OK) {
                    if (!game.select(hovered)) notice = "That piece has no legal move.";
                } else {
                    open(Screen.PAUSE);
                }
                break;
            case MOVE:
                if (b == Button.BACK) {
                    if (confirmingBreak) sounds.play(Cue.CANCEL, 0);
                    else game.undo();
                } else if (b == Button.OK) {
                    if (confirmingBreak) game.breakWall(pending);
                    else if (game.finishMove()) wallSide = game.openSides(game.active()).get(0);
                    else notice = "Move at least one square before you build.";
                } else if (confirmingBreak && pending == d) {
                    game.breakWall(d);
                } else {
                    step(d);
                }
                break;
            case WALL:
                if (b == Button.BACK) game.undo();
                else if (b == Button.OK) game.build(wallSide);
                else if (game.board.isOpen(game.active().row, game.active().col, d)) {
                    if (wallSide != d) sounds.play(Cue.NAVIGATE, 0);
                    wallSide = d;
                } else notice = "There is already a wall on that side.";
                break;
            default:
        }
        afterChange();
    }

    private void step(Dir d) {
        switch (game.step(d)) {
            case OUTER_EDGE: notice = "That is the edge of the board."; break;
            case WALL: notice = "A wall blocks the way."; break;
            case PIECE: notice = "That square is taken."; break;
            case WRONG_SHAPE:
                notice = game.active().shape == Shape.SQUARE ? "Continue straight or press OK." : "Turn 90 degrees or press OK.";
                break;
            case NO_STEPS_LEFT: notice = "Two squares is the limit. OK to stop here, Back to undo."; break;
            case WALL_BREAKABLE:
                breakSide = d;
                sounds.play(Cue.NAVIGATE, 0);
                notice = "One wall break per game.";
                break;
            default:
        }
    }

    /** Moves the highlight to the nearest of the player's own pieces in that direction. */
    private void hover(Dir d) {
        Board.Piece best = null;
        int bestCost = Integer.MAX_VALUE;
        for (Board.Piece p : game.board.pieces) {
            if (p.owner != game.current() || !game.canMove(p)) continue;
            int dr = p.row - hovered.row;
            int dc = p.col - hovered.col;
            int along = dr * d.dr + dc * d.dc;
            int across = Math.abs(dr * d.dc) + Math.abs(dc * d.dr);
            if (along > 0 && along + 2 * across < bestCost) {
                bestCost = along + 2 * across;
                best = p;
            }
        }
        if (best != null) {
            hovered = best;
            sounds.play(Cue.NAVIGATE, 0);
        }
    }

    /** Picks up whatever the game did after a button press or a timeout. */
    private void afterChange() {
        feedback.changed(game);
        score = game.score();
        if (game.phase() == Game.Phase.OVER) {
            if (screen == Screen.GAME) open(Screen.RESULT);
        } else if (game.turn() != shownTurn) {
            shownTurn = game.turn();
            clockLeft = game.rules.turnMillis();
            clockSeen = SystemClock.elapsedRealtime();
            hovered = null;
            for (Board.Piece p : game.board.pieces) {
                if (p.owner != game.current()) continue;
                if (hovered == null || (!game.canMove(hovered) && game.canMove(p))) hovered = p;
            }
            if (!game.skipped().isEmpty()) {
                StringBuilder who = new StringBuilder();
                for (int p : game.skipped()) who.append(who.length() == 0 ? "" : " and ").append("Player ").append(p + 1);
                notice = who + " skipped. No legal move.";
            }
        }
        scheduleAi();
    }

    private boolean clockRuns() {
        return screen == Screen.GAME && game.turn() > 0 && game.phase() != Game.Phase.OVER
                && game.rules.turnMillis() > 0;
    }

    private void tick() {
        if (!clockRuns()) return;
        long now = SystemClock.elapsedRealtime();
        clockLeft -= now - clockSeen;
        clockSeen = now;
        if (clockLeft <= 0) {
            if (pendingAi != null) {
                removeCallbacks(pollAi);
                pollAi.run();
                return;
            }
            notice = playerName(game.current()) + " timed out. Random wall built.";
            breakSide = null;
            game.timeOut();
            afterChange();
        }
        postInvalidateDelayed(200);
    }

    // TV and phone share the same screens, commands, board painter and clock.
    public interface BackListener { void active(boolean active); }
    private BackListener backListener;
    private Mobile mobile;
    public void setBackListener(BackListener listener) { backListener = listener; }
    public boolean systemBack() {
        if (screen == Screen.HOME) return false;
        press(Button.BACK);
        invalidate();
        return true;
    }
    public void enableTouchLayout() { mobile = new Mobile(); }

    @Override public boolean onTouchEvent(android.view.MotionEvent event) {
        return mobile == null ? super.onTouchEvent(event) : mobile.touch(event);
    }

    @Override public boolean performClick() {
        if (mobile == null) return super.performClick();
        super.performClick();
        if (mobile.click != null) mobile.click.run();
        else press(Button.OK);
        invalidate();
        return true;
    }

    private static final class Target {
        final float x, y, w, h;
        final Runnable tap;
        Target(float x, float y, float w, float h, Runnable tap) {
            this.x=x; this.y=y; this.w=w; this.h=h; this.tap=tap;
        }
        boolean contains(float px, float py) {
            return px>=x && px<x+w && py>=y && py<y+h;
        }
    }

    private final class Mobile {
        final List<Target> targets = new java.util.ArrayList<>();
        float unit, w, h, scroll, limit, downX, downY, startScroll, left, width;
        boolean dragging, tracking;
        Screen drawn;
        int turn, player;
        Game.Phase phase;
        TouchBoard board;
        Target pressed;
        Runnable click;

        void reset() {
            tracking = false;
            drawn = null;
            scroll = limit = 0;
        }

        boolean valid() {
            return screen == drawn && (screen != Screen.GAME ||
                    (game.turn()==turn && game.current()==player && game.phase()==phase));
        }

        boolean touch(android.view.MotionEvent e) {
            if (unit == 0) return true;
            int action = e.getActionMasked();
            if (action == android.view.MotionEvent.ACTION_CANCEL || e.getPointerCount()!=1) {
                tracking = false;
                return true;
            }
            float x=e.getX()/unit, y=e.getY()/unit;
            if (action == android.view.MotionEvent.ACTION_DOWN) {
                tracking = valid();
                downX=x; downY=y; startScroll=scroll; dragging=false;
                pressed=null;
                for (Target t : targets) {
                    if (y<62 && screen!=Screen.GAME && screen!=Screen.PAUSE && screen!=Screen.RESULT
                            && (screen==Screen.HOME || t!=targets.get(0))) continue;
                    if (t.contains(x,y)) pressed=t;
                }
                return true;
            }
            if (!tracking) return true;
            if (Math.abs(y-downY)>8 || Math.abs(x-downX)>8) dragging=true;
            if (dragging) scroll=Math.max(0,Math.min(limit,startScroll+downY-y));
            if (action == android.view.MotionEvent.ACTION_UP) {
                tracking=false;
                tick();
                if (!dragging && valid()) {
                    if (pressed!=null && pressed.contains(x,y)) click=pressed.tap;
                    else if (pressed==null && screen==Screen.GAME) click=()->boardTap(board.cell(x,y));
                    if (click!=null) {
                        try { GameView.this.performClick(); }
                        finally { click=null; }
                    }
                    drawn=null; // No second tap against stale controls.
                }
            }
            invalidate();
            return true;
        }

        void boardTap(int cell) {
            if (cell<0 || aiPlaying() || choosingShape || breakSide!=null) return;
            int row=cell/Board.SIZE, col=cell%Board.SIZE;
            switch (game.phase()) {
                case PLACE:
                    cursorRow=row; cursorCol=col;
                    press(Button.OK);
                    break;
                case SELECT:
                    Board.Piece p=game.board.pieceAt(row,col);
                    if (p!=null && p.owner==game.current() && game.canMove(p)) {
                        hovered=p;
                        press(Button.OK);
                    } else notice="Tap one of your movable pieces.";
                    break;
                case MOVE:
                    Dir[] path=TouchBoard.route(game,row,col);
                    if (path.length==0) notice="Tap an adjacent square or a marked destination.";
                    for (Dir d : path) {
                        if (!valid() || breakSide!=null) break;
                        press(Button.values()[d.ordinal()]);
                    }
                    break;
                case WALL:
                    for (Dir d : Dir.values()) {
                        if (game.active().row+d.dr==row && game.active().col+d.dc==col)
                            press(Button.values()[d.ordinal()]);
                    }
                    break;
                default:
            }
        }

        void draw(Canvas c) {
            float density=getResources().getDisplayMetrics().density;
            // Keep a usable board and controls on compact windows; cap growth on tablets.
            float scale=Math.min(Math.min(getWidth(),getHeight())/320f,
                    Math.max(getWidth(),getHeight())/560f);
            float next=Math.min(scale,Math.max(density,Math.min(getWidth(),getHeight())/540f));
            if (next<=0) return;
            if (unit!=next || w!=getWidth()/next || h!=getHeight()/next) reset();
            unit=next; w=getWidth()/unit; h=getHeight()/unit;
            if (!valid()) tracking=false;
            drawn=screen;
            if (game!=null) { turn=game.turn(); player=game.current(); phase=game.phase(); }
            targets.clear();
            c.save();
            c.scale(unit,unit);
            image(c,art.background,0,0,w,h);
            if (screen==Screen.GAME || screen==Screen.PAUSE || screen==Screen.RESULT) {
                board=new TouchBoard(w,h);
                c.save();
                c.translate(board.x,board.y);
                c.scale(board.size/BOARD,board.size/BOARD);
                c.translate(-BX,-BY);
                drawBoard(c);
                c.restore();
                panel(c);
            } else page(c);
            c.restore();
        }

        void label(Canvas c,String s,float x,float y,float max,float size,int color) {
            text(c,s,x,y,fit(s,size,max,bold),color,bold);
        }

        void button(Canvas c,String s,float x,float y,float span,boolean primary,Runnable tap) {
            box(c,x,y+2,x+span,y+46,10,primary?Art.TEXT:Art.GROOVE);
            label(c,s,x+10,y+30,span-20,17,primary?Art.INK:Art.TEXT);
            targets.add(new Target(x,y,span,48,tap));
        }

        void item(Canvas c,String title,int i,float x,float y,float span) {
            button(c,title,x,y,span,i==focus,()->{focus=i;press(Button.OK);});
        }

        void page(Canvas c) {
            width=Math.min(w-32,700); left=(w-width)/2;
            boolean home=screen==Screen.HOME;
            String name=home?getContext().getString(com.wallgo.tv.R.string.app_name):screen==Screen.DIFFICULTY?"Play against AI":
                    screen==Screen.RULES?"Rules and settings":screen==Screen.HELP?"How to play":
                    screen==Screen.DOCUMENT?document.title:"Discard this match?";
            label(c,name,left,39,width-(home?140:85),home?34:25,Art.TEXT);
            if (!home) button(c,"Back",left+width-76,5,76,false,()->press(Button.BACK));
            else for(int i=0;i<4;i++) image(c,art.piece[i],left+width-132+i*34,13,30,30);
            float top=62;
            c.save();
            c.clipRect(0,top,w,h);
            float y=top-scroll;
            if (home) {
                String[] items=homeItems();
                int columns=width>=490?2:1;
                float span=(width+8)/columns;
                float pitch=Math.min(64,(h-top-10)/((items.length+columns-1)/columns));
                pitch=Math.max(49,pitch);
                for(int i=0;i<items.length;i++)
                    item(c,items[i],i,left+(i%columns)*span,y+(i/columns)*pitch,span-8);
                y+=((items.length+columns-1)/columns)*pitch;
            } else if(screen==Screen.DIFFICULTY) {
                y=wrap(c,"You are Player 1. A coin flip decides who starts.",left,y+17,width,16,Art.MUTED,regular);
                for(Computer.Level level:Computer.Level.values()) {
                    item(c,(level.ordinal()+1)+"    "+level.name,level.ordinal(),left,y,width);
                    y+=50;
                }
            } else if(screen==Screen.CONFIRM) {
                y=wrap(c,"Your current game will be lost.",left,y+20,width,17,Art.MUTED,regular)+10;
                item(c,"Keep match",0,left,y,width);
                item(c,confirmation.origin!=Screen.PAUSE?"Start new match":
                        confirmation.selection==1?"Restart match":"Quit to menu",1,left,y+54,width);
                y+=106;
            } else if(screen==Screen.DOCUMENT) {
                y=wrap(c,document.date,left,y+17,width,15,Art.MUTED,regular);
                for (InfoDocument.Line line : document.paragraphs) {
                    y=wrap(c,line.text,left,y+(line.heading?16:7),width,line.heading?19:17,
                            line.heading?Art.CONFIRMED:Art.TEXT,line.heading?bold:regular);
                }
            } else if(screen==Screen.HELP) {
                y=wrap(c,"Tap a piece, then a marked destination. Tap each step to choose a bend. Choose wall, select a side, then tap Build.",left,y+20,width,17,Art.CONFIRMED,bold);
                for(String s:HELP) y=wrap(c,s,left,y+12,width,17,Art.TEXT,regular);
            } else {
                item(c,"Next game timer  ·  "+Rule.TIMER.choices[rules.get(Rule.TIMER)],0,left,y,width);
                item(c,"Reset to 45 seconds",Rule.values().length,left,y+50,width);
                y+=114;
                for(Rule r:Rule.values()) {
                    label(c,r.title+"  ·  "+r.choices[rules.get(r)],left,y+17,width,17,statusColor(r));
                    y=wrap(c,r.note,left,y+42,width,16,Art.TEXT,regular);
                }
            }
            c.restore();
            limit=Math.max(0,y+scroll+12-h);
            if (scroll>limit) { scroll=limit; invalidate(); }
            if(limit>0) {
                float track=h-top, thumb=track*track/(track+limit), y0=top+scroll/limit*(track-thumb);
                box(c,w-7,y0,w-4,y0+thumb,2,Art.MUTED);
            }
        }

        void panel(Canvas c) {
            float x=board.panelX, y=board.panelY, span=board.panelWidth;
            if (screen==Screen.PAUSE) {
                label(c,"Paused",x,y+26,span,26,Art.TEXT);
                for(int i=0;i<PAUSE.length;i++) item(c,PAUSE[i],i,x,y+42+i*52,span);
                return;
            }
            float half=(span-8)/2;
            if (screen==Screen.RESULT) {
                List<Integer> winners=score.winners();
                boolean draw=winners.size()>1;
                int winner=winners.get(0);
                String title=draw?"Draw":difficulty!=null && winner==0?"You win":playerName(winner)+" wins";
                label(c,title,x,y+22,span,23,draw?Art.TEXT:Art.PLAYER[winner]);
                String reason=game.ending()==Game.Ending.DEADLOCK?"No moves left":"Territories separated";
                if (draw) reason+="  ·  Tied totals and areas";
                else if (tiedOnTotal(winner)) reason+="  ·  Largest area wins";
                label(c,reason,x,y+44,span,15,Art.MUTED);
                for(int i=0;i<game.players;i++) label(c,playerName(i)+"    "+score.total[i]+
                        " squares    ·    Largest "+score.largest[i],x,y+71+i*26,span,16,Art.PLAYER[i]);
                for(int i=0;i<2;i++) item(c,RESULT[i],i,x+i*(half+8),y+168,half);
                return;
            }
            int me=game.current();
            String title=playerName(me)+(clockRuns()?"   "+((clockLeft+999)/1000)+" s":"");
            label(c,title,x,y+21,span-92,21,Art.PLAYER[me]);
            button(c,"Pause",x+span-82,y,82,false,()->press(Button.MENU));
            String hint;
            if (aiPlaying()) hint=difficulty.name+"  ·  Thinking…";
            else if (phase==Game.Phase.PLACE) hint=choosingShape?"Choose your piece":
                    "Tap an empty cell  ·  "+(placing==Shape.SQUARE?"Square":"Round");
            else if (phase==Game.Phase.SELECT) hint="Tap your piece";
            else if (phase==Game.Phase.WALL) hint="Pick a side, then build";
            else if (breakSide!=null) hint="Break this wall and move?";
            else hint=game.stepsUsed()==2?"Ready to build":"Tap a step or destination";
            label(c,hint,x,y+44,span-88,15,Art.TEXT);
            String message=notice.replace("press OK","choose a wall").replace("OK to stop here, Back to undo.","Choose wall or undo.");
            if (message.isEmpty() && game.players>2 && phase!=Game.Phase.PLACE)
                message=game.breaksLeft(me)>0?"1 wall break available":"Wall break used";
            label(c,message,x,y+67,span,14,Art.UNCONFIRMED);
            float slot=span/game.players;
            for(int i=0;i<game.players;i++) {
                String value=phase==Game.Phase.PLACE?game.piecesLeftToPlace(i)+" left":score.total[i]+" pts";
                label(c,"P"+(i+1)+"  "+value,x+i*slot,y+91,slot-4,14,Art.PLAYER[i]);
            }
            if(aiPlaying()) return;
            float room=h-y;
            if (room>=309 && span>=285) {
                String tip;
                if (phase==Game.Phase.PLACE) tip=choosingShape?"Choose either piece first. Your other piece will be placed later.":
                        "Place one piece per turn. Occupied squares are unavailable.";
                else if (phase==Game.Phase.SELECT) tip="Squares move one or two spaces straight. Rounds move one space and may turn for a second step.";
                else if (phase==Game.Phase.WALL) tip="The preview shows your wall. Tap another side to change it, or go back to adjust the move.";
                else tip=breakSide!=null?"Breaking this wall uses your only wall break for the match.":
                        "Tap a dot to move. To choose a specific bend, tap each step. Then choose a wall.";
                float tipY=y+214;
                box(c,x,tipY,x+span,tipY+86,10,Art.PANEL);
                wrap(c,tip,x+10,tipY+21,span-20,14,Art.MUTED,regular);
            }
            y+=106;
            if(phase==Game.Phase.PLACE) {
                if (choosingShape) {
                    for(Shape s:Shape.values()) {
                        button(c,s==Shape.SQUARE?"Square":"Round",x+(s==Shape.SQUARE?0:half+8),y,half,
                                s==placing,()->{placing=s;press(Button.OK);});
                    }
                } else if (game.canPlace(Shape.SQUARE) && game.canPlace(Shape.ROUND)) {
                    button(c,"Change shape",x,y,span,false,()->press(Button.BACK));
                }
            } else if (phase==Game.Phase.MOVE || phase==Game.Phase.WALL) {
                boolean wall=phase==Game.Phase.WALL;
                if(wall) {
                    String[] names={"Up","Right","Down","Left"};
                    for(Dir d:Dir.values()) if(game.board.isOpen(game.active().row,game.active().col,d)) {
                        button(c,names[d.ordinal()],x+d.ordinal()*span/4,y,span/4-3,
                                wallSide==d,()->press(Button.values()[d.ordinal()]));
                    }
                    y+=52;
                }
                button(c,breakSide!=null?"Cancel":wall?"Back":"Undo",x,y,half,false,()->press(Button.BACK));
                if(wall || breakSide!=null || game.canFinishMove())
                    button(c,wall?"Build wall":breakSide!=null?"Break wall":"Choose wall",
                            x+half+8,y,half,true,()->press(Button.OK));
            }
        }
    }

    // ---- Drawing ----

    @Override
    protected void onDraw(Canvas canvas) {
        tick();
        canvas.drawColor(Art.INK);
        if (mobile != null) {
            mobile.draw(canvas);
            return;
        }
        float scale = Math.min(getWidth() / (float) W, getHeight() / (float) H);
        canvas.save();
        canvas.translate((getWidth() - W * scale) / 2, (getHeight() - H * scale) / 2);
        canvas.scale(scale, scale);
        image(canvas, art.background, 0, 0, W, H);
        switch (screen) {
            case HOME: drawHome(canvas); break;
            case CONFIRM: drawConfirmation(canvas); break;
            case DIFFICULTY: drawDifficulty(canvas); break;
            case RULES: drawRules(canvas); break;
            case HELP: drawHelp(canvas); break;
            case DOCUMENT: drawDocument(canvas); break;
            default:
                drawBoard(canvas);
                if (screen == Screen.GAME) drawTurnPanel(canvas);
                else if (screen == Screen.PAUSE) drawPause(canvas);
                else drawResult(canvas);
        }
        canvas.restore();
    }

    private void drawDifficulty(Canvas c) {
        text(c, "Play against AI", 104, 185, 88, Art.TEXT, bold);
        text(c, "You are Player 1. A coin flip decides who starts.", 108, 263, 38, Art.MUTED, regular);
        Computer.Level[] levels = Computer.Level.values();
        String[] names = new String[levels.length];
        for (int i = 0; i < names.length; i++) names[i] = (i + 1) + "    " + levels[i].name;
        menu(c, names, 104, 345, 680);
        String[] descriptions = {
                "Explores the board and often overlooks territory.",
                "Looks for immediate gains, with occasional mistakes.",
                "Considers your reply before choosing a wall.",
                "Plans several moves ahead and watches for trapped pieces.",
                "Searches deeper, especially when few moves remain."};
        box(c, 860, 345, PR, 803, 18, Art.PANEL);
        text(c, levels[focus].name, 918, 439, 54, Art.TEXT, bold);
        wrap(c, descriptions[focus], 918, 520, 824, 38, Art.MUTED, regular);
        text(c, "Up / Down to choose     OK to start     Back to return", 108, 955, 34, Art.MUTED, regular);
    }

    private void drawHome(Canvas c) {
        text(c, getContext().getString(com.wallgo.tv.R.string.app_name), 104, 225, 130, Art.TEXT, bold);
        text(c, "Move a piece. Build a wall. Hold the most ground.", 110, 305, 38, Art.MUTED, regular);
        String[] items = homeItems();
        menu(c, items, 104, 350, 700, items == HOME ? 82 : 73);
        // A small still life made from the game's own pieces.
        for (int r = 0; r < 4; r++) {
            for (int col = 0; col < 4; col++) image(c, art.tile, 1090 + col * 178, 190 + r * 178, 160, 160);
        }
        int[][] at = {{0, 1}, {2, 0}, {1, 3}, {3, 2}};
        for (int i = 0; i < 4; i++) {
            float x = 1090 + at[i][1] * 178;
            float y = 190 + at[i][0] * 178;
            image(c, art.piece[i], x + 15, y + 15, 130, 130);
            image(c, art.wall[i], x - 9, i % 2 == 0 ? y + 160 : y - 18, 178, 18);
        }
    }

    private void drawRules(Canvas c) {
        Rule[] all = Rule.values();
        text(c, "Rules and settings", 104, 120, 60, Art.TEXT, bold);
        text(c, "Browse the rules with Up / Down. Timer changes apply to the next game.",
                106, 170, 30, Art.MUTED, regular);
        float y = 200;
        for (int i = 0; i <= all.length; i++, y += 62) {
            boolean on = focus == i;
            if (on) box(c, 90, y, 1190, y + 58, 10, Art.TEXT);
            int color = on ? Art.INK : Art.TEXT;
            if (i == all.length) {
                text(c, "Reset timer to 45 seconds", 134, y + 40, 29, color, bold);
                break;
            }
            Rule r = all[i];
            paint.setColor(statusColor(r));
            c.drawCircle(112, y + 29, 8, paint);
            text(c, r.title, 134, y + 40, fit(r.title, 29, 555, bold), color, bold);
            String value = r.choices[rules.get(r)];
            text(c, value, 710, y + 40, fit(value, 28, 460, regular), color, regular);
        }
        box(c, 1230, 200, PR, 1004, 18, Art.PANEL);
        if (focus == all.length) {
            wrap(c, "Restore the default turn timer.", 1262, 260, 520, 32, Art.TEXT, regular);
            return;
        }
        Rule r = all[focus];
        float ty = wrap(c, r.title, 1262, 262, 520, 40, Art.TEXT, bold) + 14;
        ty = wrap(c, statusText(r), 1262, ty, 520, 30, statusColor(r), bold) + 14;
        ty = wrap(c, r.note, 1262, ty, 520, 29, Art.TEXT, regular) + 26;
        for (int i = 0; i < r.choices.length; i++) {
            boolean chosen = rules.get(r) == i;
            paint.setColor(chosen ? Art.TEXT : Art.GROOVE);
            c.drawCircle(1274, ty - 10, 10, paint);
            String label = r.choices[i] + (r == Rule.TIMER && i == r.defaultChoice ? " (default)" : "");
            ty = wrap(c, label, 1300, ty, 482, 28, chosen ? Art.TEXT : Art.MUTED, chosen ? bold : regular) + 8;
        }
        text(c, r == Rule.TIMER ? "Left / Right to change, Back when done" : "Back to return", 1262, 974, 26, Art.MUTED, regular);
    }

    private int statusColor(Rule r) {
        return r == Rule.FOUR || r == Rule.ROUND || !rules.isDefault(r) ? Art.UNCONFIRMED : Art.CONFIRMED;
    }

    private String statusText(Rule r) {
        if (r == Rule.FOUR || r == Rule.ROUND) return "Includes an unconfirmed default";
        return rules.isDefault(r) ? "Wall Go II" : "Custom timer";
    }

    private void drawDocument(Canvas c) {
        text(c, document.title, 156, 132, 58, Art.TEXT, bold);
        text(c, document.date, 158, 186, 30, Art.MUTED, regular);
        box(c, 150, 220, 1770, 930, 18, Art.PANEL);
        for (InfoDocument.Line line : document.pages.get(document.page)) {
            Typeface face = line.heading ? bold : regular;
            float size = line.heading ? InfoDocument.HEAD : InfoDocument.BODY;
            text(c, line.text, 205, 260 + line.offset,
                    fit(line.text, size, InfoDocument.WIDTH, face),
                    line.heading ? Art.CONFIRMED : Art.TEXT, face);
        }
        text(c, "Arrows  change page      Back  return to menu", 156, 995, 31, Art.MUTED, regular);
        text(c, "Page " + (document.page + 1) + " / " + document.pages.size(),
                1530, 995, 32, Art.TEXT, bold);
    }

    private void drawHelp(Canvas c) {
        text(c, "How to play", 104, 130, 64, Art.TEXT, bold);
        float y = 220;
        for (String line : HELP) y = wrap(c, line, 104, y, 1010, 32, Art.TEXT, regular) + 18;
        box(c, 1190, 180, PR, 900, 18, Art.PANEL);
        String[][] keys = {
                {"Arrows", "Choose a piece, a step or a side"},
                {"OK", "Confirm"},
                {"Back", "Undo, until the wall is built"},
                {"Menu", "Pause (Play/Pause works too)"}};
        float ky = 250;
        for (String[] k : keys) {
            text(c, k[0], 1230, ky, 36, Art.TEXT, bold);
            ky = wrap(c, k[1], 1230, ky + 44, 550, 30, Art.MUTED, regular) + 34;
        }
        wrap(c, "The one-step round move and 4-player setup are app defaults, unconfirmed by the show.",
                1230, 780, 550, 30, Art.UNCONFIRMED, regular);
        text(c, "Press Back to return", 104, 990, 32, Art.MUTED, regular);
    }

    private float cellX(float col) { return BX + GAP + col * PITCH; }
    private float cellY(float row) { return BY + GAP + row * PITCH; }

    private void drawBoard(Canvas c) {
        Game.LastMove last = game.lastMove();
        box(c, BX, BY, BX + BOARD, BY + BOARD, 14, Art.EDGE);
        box(c, BX + GAP / 2f, BY + GAP / 2f, BX + BOARD - GAP / 2f, BY + BOARD - GAP / 2f, 8, Art.GRID);
        for (int i = 0; i < Board.SIZE; i++) {
            text(c, String.valueOf((char) ('A' + i)), cellX(i) + CELL / 2f - 9, BY - 14, 26, Art.MUTED, bold);
            text(c, String.valueOf(i + 1), BX - 32, cellY(i) + CELL / 2f + 9, 26, Art.MUTED, bold);
        }
        for (int r = 0; r < Board.SIZE; r++) {
            for (int col = 0; col < Board.SIZE; col++) {
                float x = cellX(col);
                float y = cellY(r);
                image(c, art.tile, x, y, CELL, CELL);
                int owner = score.owner[r][col];
                if (owner >= 0) box(c, x, y, x + CELL, y + CELL, 6, Art.alpha(Art.PLAYER[owner], 120));
                // Tint the tile only. Walls, reach markers, pieces and focus draw above it.
                if (last != null && last.includes(r, col)) {
                    box(c, x, y, x + CELL, y + CELL, 6, 0xA8FFE34A);
                }
            }
        }
        for (int r = 0; r < Board.SIZE; r++) {
            for (int col = 0; col < Board.SIZE; col++) {
                for (Dir d : new Dir[]{Dir.RIGHT, Dir.DOWN}) {
                    int owner = game.board.wallOwner(r, col, d);
                    if (owner != Board.NONE) drawWall(c, r, col, d, owner);
                }
            }
        }
        boolean playing = screen == Screen.GAME;
        int me = game.current();
        Game.Phase phase = game.phase();
        if (playing && phase == Game.Phase.MOVE) {
            boolean[][] reach = game.reachable();
            paint.setColor(Art.PLAYER[me]);
            for (int r = 0; r < Board.SIZE; r++) {
                for (int col = 0; col < Board.SIZE; col++) {
                    if (!reach[r][col]) continue;
                    paint.setColor(Art.INK);
                    c.drawCircle(cellX(col) + CELL / 2f, cellY(r) + CELL / 2f, 17, paint);
                    paint.setColor(Art.PLAYER[me]);
                    c.drawCircle(cellX(col) + CELL / 2f, cellY(r) + CELL / 2f, 12, paint);
                }
            }
        }
        drawPieces(c);
        if (!playing || aiPlaying()) return;
        if (phase == Game.Phase.PLACE) {
            if (game.board.pieceAt(cursorRow, cursorCol) == null) {
                paint.setAlpha(130);
                token(c, me, placing, cellX(cursorCol), cellY(cursorRow), 135);
                paint.setAlpha(255);
            }
            ring(c, cursorRow, cursorCol, me);
        } else if (phase == Game.Phase.SELECT) {
            ring(c, hovered.row, hovered.col, me);
        } else {
            Board.Piece p = game.active();
            ring(c, p.row, p.col, me);
            if (phase == Game.Phase.WALL) {
                outlineWall(c, p.row, p.col, wallSide);
                drawWall(c, p.row, p.col, wallSide, me);
            } else if (breakSide != null) {
                outlineWall(c, p.row, p.col, breakSide);
                drawWall(c, p.row, p.col, breakSide, game.board.wallOwner(p.row, p.col, breakSide));
            }
        }
    }

    /** Pieces slide towards their square instead of jumping. */
    private void drawPieces(Canvas c) {
        List<Board.Piece> pieces = game.board.pieces;
        if (drawnAt.length != pieces.size()) {
            float[][] grown = new float[pieces.size()][];
            for (int i = 0; i < grown.length; i++) {
                Board.Piece p = pieces.get(i);
                grown[i] = i < drawnAt.length ? drawnAt[i] : new float[]{p.row, p.col};
            }
            drawnAt = grown;
        }
        boolean sliding = false;
        for (int i = 0; i < drawnAt.length; i++) {
            Board.Piece p = pieces.get(i);
            float[] at = drawnAt[i];
            float dr = p.row - at[0];
            float dc = p.col - at[1];
            if (Math.abs(dr) + Math.abs(dc) < 0.03f) {
                at[0] = p.row;
                at[1] = p.col;
            } else {
                at[0] += dr * 0.35f;
                at[1] += dc * 0.35f;
                sliding = true;
            }
            token(c, p.owner, p.shape, cellX(at[1]), cellY(at[0]), 255);
        }
        if (sliding) postInvalidateOnAnimation();
    }

    private void token(Canvas c, int owner, Shape shape, float x, float y, int alpha) {
        for (int inset : new int[]{9, 14}) {
            paint.setColor(Art.alpha(inset == 9 ? Art.INK : Art.PLAYER[owner], alpha));
            rect.set(x + inset, y + inset, x + CELL - inset, y + CELL - inset);
            if (shape == Shape.ROUND) c.drawOval(rect, paint);
            else c.drawRoundRect(rect, 8, 8, paint);
        }
        text(c, String.valueOf(owner + 1), x + 40, y + 71, 48, Art.alpha(Art.INK, alpha), bold);
    }

    private void ring(Canvas c, int row, int col, int player) {
        float x = cellX(col);
        float y = cellY(row);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(14);
        paint.setColor(Art.INK);
        rect.set(x, y, x + CELL, y + CELL);
        c.drawRoundRect(rect, 10, 10, paint);
        paint.setStrokeWidth(8);
        paint.setColor(Art.PLAYER[player]);
        c.drawRoundRect(rect, 10, 10, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    /** Puts the wall's slot into rect: the gap on one side of a square, including both corners. */
    private void wallSlot(int row, int col, Dir d) {
        float x = cellX(col);
        float y = cellY(row);
        if (d == Dir.LEFT || d == Dir.RIGHT) {
            float left = d == Dir.LEFT ? x - GAP : x + CELL;
            rect.set(left, y - GAP / 2f, left + GAP, y + CELL + GAP / 2f);
        } else {
            float top = d == Dir.UP ? y - GAP : y + CELL;
            rect.set(x - GAP / 2f, top, x + CELL + GAP / 2f, top + GAP);
        }
    }

    private void drawWall(Canvas c, int row, int col, Dir d, int owner) {
        wallSlot(row, col, d);
        if (d == Dir.LEFT || d == Dir.RIGHT) {
            float cx = rect.centerX();
            float cy = rect.centerY();
            c.save();
            c.rotate(90, cx, cy);
            image(c, art.wall[owner], cx - PITCH / 2f, cy - GAP / 2f, PITCH, GAP);
            c.restore();
        } else {
            image(c, art.wall[owner], rect.left, rect.top, PITCH, GAP);
        }
    }

    private void outlineWall(Canvas c, int row, int col, Dir d) {
        wallSlot(row, col, d);
        box(c, rect.left - 7, rect.top - 7, rect.right + 7, rect.bottom + 7, 8, Art.FOCUS);
    }

    private void drawTurnPanel(Canvas c) {
        int me = game.current();
        box(c, PX, BY, PR, BY + 210, 18, Art.PLAYER[me]);
        Game.Phase phase = game.phase();
        Shape shape = phase == Game.Phase.PLACE ? placing
                : phase == Game.Phase.SELECT ? hovered.shape : game.active().shape;
        token(c, me, shape, PX + 40, BY + 50, 255);
        text(c, playerName(me), PX + 185, BY + 100, 68, Art.INK, bold);
        String name = shape == Shape.SQUARE ? "Square" : "Round";
        String what;
        if (phase == Game.Phase.PLACE) what = (choosingShape ? "Choose shape  /  " : "Place  /  ") + name;
        else if (phase == Game.Phase.SELECT) what = "Pick a piece  /  " + name;
        else if (phase == Game.Phase.WALL) what = "Choose a wall side";
        else if (game.stepsUsed() == 2) what = "Press OK to build";
        else what = shape == Shape.SQUARE ? "Square  /  1 or 2 straight" : "Round  /  1, then optional turn";
        if (aiPlaying()) what = difficulty.name + (phase == Game.Phase.PLACE ? "  /  Placing" : "  /  Thinking");
        text(c, what, PX + 185, BY + 160, fit(what, 34, 505, regular), Art.INK, regular);
        if (clockRuns()) {
            String left = String.valueOf((Math.max(0, clockLeft) + 999) / 1000);
            paint.setTypeface(bold);
            paint.setTextSize(76);
            text(c, left, PR - 34 - paint.measureText(left), BY + 104, 76, Art.INK, bold);
        }

        String[][] keys = {
                choosingShape ? new String[]{"Arrows  switch shape", "OK  choose shape", "Back  pause"}
                        : new String[]{"Arrows  move the cursor", "OK  place here",
                        game.canPlace(Shape.SQUARE) && game.canPlace(Shape.ROUND) ? "Back  change shape" : "Back  pause"},
                {"Arrows  switch piece", "OK  pick it up", "Back  pause"},
                breakSide != null ? new String[]{"Break the highlighted wall?", "OK  break and step through", "Back  cancel"}
                        : new String[]{"Arrows  step", "OK  finish moving", "Back  undo"},
                {"Arrows  choose a side", "OK  build the wall", "Back  return to moving"}};
        float y = BY + 255;
        String[] hints = aiPlaying() ? new String[]{"AI is choosing a " +
                (phase == Game.Phase.PLACE ? "square." : "move and wall."), "Back or Menu  pause"}
                : keys[game.phase().ordinal()];
        for (String k : hints) {
            text(c, k, PX + 8, y, 32, Art.MUTED, regular);
            y += 44;
        }
        if (!notice.isEmpty()) wrap(c, notice, PX + 8, y + 8, PR - PX - 16, 27, Art.UNCONFIRMED, bold);
        drawPlayers(c, BY + BOARD - game.players * 92);
    }

    private void drawPlayers(Canvas c, float top) {
        text(c, "Squares sealed off so far", PX + 8, top - 20, 28, Art.MUTED, regular);
        for (int p = 0; p < game.players; p++) {
            float y = top + p * 92;
            box(c, PX, y, PR, y + 82, 12, Art.PANEL);
            image(c, art.piece[p], PX + 16, y + 11, 60, 60);
            text(c, playerName(p), PX + 96, y + 54, 36, Art.TEXT, bold);
            String extra = "";
            if (game.phase() == Game.Phase.PLACE) extra = game.piecesLeftToPlace(p) + " to place";
            else if (game.breaksLeft(p) > 0) extra = "1 wall break";
            else if (game.players > 2) extra = "break used";
            text(c, extra, PX + 280, y + 53, 30, Art.MUTED, regular);
            number(c, score.total[p], y + 57);
        }
    }

    private void number(Canvas c, int value, float y) {
        String s = String.valueOf(value);
        paint.setTypeface(bold);
        paint.setTextSize(46);
        text(c, s, PR - 28 - paint.measureText(s), y, 46, Art.TEXT, bold);
    }

    private void drawConfirmation(Canvas c) {
        String action = confirmation.origin != Screen.PAUSE ? "Start new match"
                : confirmation.selection == 1 ? "Restart match" : "Quit to menu";
        text(c, "Discard this match?", 104, 235, 78, Art.TEXT, bold);
        text(c, "Your current game will be lost.", 110, 315, 38, Art.MUTED, regular);
        menu(c, new String[]{"Keep match", action}, 104, 395, 700);
    }

    private void drawPause(Canvas c) {
        text(c, "Paused", PX, BY + 90, 80, Art.TEXT, bold);
        menu(c, PAUSE, PX, BY + 150, PR - PX);
        drawPlayers(c, BY + BOARD - game.players * 92);
    }

    private void drawResult(Canvas c) {
        List<Integer> winners = score.winners();
        boolean shared = winners.size() > 1;
        String title = shared ? "Draw"
                : difficulty != null && winners.get(0) == 0 ? "You win" : playerName(winners.get(0)) + " wins";
        text(c, title, PX, BY + 80, 78, shared ? Art.TEXT : Art.PLAYER[winners.get(0)], bold);
        String why = game.ending() == Game.Ending.DEADLOCK
                ? "Nobody can move. Mixed areas score zero." : "All players are separated.";
        if (shared) why += " Totals and largest areas are tied.";
        else if (tiedOnTotal(winners.get(0))) why += " Largest area breaks the tie.";
        wrap(c, why, PX, BY + 140, PR - PX, 32, Art.MUTED, regular);
        float y = BY + 306;
        text(c, "Largest area", PX + 330, y - 14, 26, Art.MUTED, regular);
        text(c, "Total", PR - 92, y - 14, 26, Art.MUTED, regular);
        for (int p = 0; p < game.players; p++, y += 92) {
            box(c, PX, y, PR, y + 82, 12, Art.PANEL);
            if (winners.contains(p)) box(c, PX, y, PX + 10, y + 82, 4, Art.PLAYER[p]);
            image(c, art.piece[p], PX + 24, y + 11, 60, 60);
            text(c, playerName(p), PX + 104, y + 54, 36, Art.TEXT, bold);
            text(c, String.valueOf(score.largest[p]), PX + 330, y + 54, 36, Art.MUTED, regular);
            number(c, score.total[p], y + 57);
        }
        menu(c, RESULT, PX, BY + BOARD - 184, PR - PX);
    }

    private boolean tiedOnTotal(int winner) {
        for (int p = 0; p < game.players; p++) {
            if (p != winner && score.total[p] == score.total[winner]) return true;
        }
        return false;
    }

    private void menu(Canvas c, String[] items, float x, float y, float width) {
        menu(c, items, x, y, width, 94);
    }

    private void menu(Canvas c, String[] items, float x, float y, float width, int pitch) {
        for (int i = 0; i < items.length; i++, y += pitch) {
            boolean on = focus == i;
            box(c, x, y, x + width, y + pitch - 12, 14, on ? Art.TEXT : Art.PANEL);
            text(c, items[i], x + 32, y + pitch / 2f + 8, 40, on ? Art.INK : Art.TEXT, on ? bold : regular);
        }
    }

    // ---- Drawing helpers ----

    private void image(Canvas c, Bitmap b, float x, float y, float w, float h) {
        rect.set(x, y, x + w, y + h);
        c.drawBitmap(b, null, rect, paint);
    }

    private void box(Canvas c, float l, float t, float r, float b, float radius, int color) {
        paint.setColor(color);
        rect.set(l, t, r, b);
        c.drawRoundRect(rect, radius, radius, paint);
        paint.setColor(Art.INK);
    }

    private void text(Canvas c, String s, float x, float y, float size, int color, Typeface face) {
        paint.setTypeface(face);
        paint.setTextSize(size);
        paint.setColor(color);
        c.drawText(s, x, y, paint);
        paint.setColor(Art.INK);
    }

    /** The largest size up to max at which the text fits the width. */
    private float fit(String s, float max, float width, Typeface face) {
        paint.setTypeface(face);
        paint.setTextSize(max);
        float w = paint.measureText(s);
        return w <= width ? max : max * width / w;
    }

    /** Draws text over as many lines as it needs and returns the baseline for whatever follows. */
    private float wrap(Canvas c, String s, float x, float y, float width, float size, int color, Typeface face) {
        paint.setTypeface(face);
        paint.setTextSize(size);
        StringBuilder line = new StringBuilder();
        for (String word : s.split(" ")) {
            if (line.length() > 0 && paint.measureText(line + " " + word) > width) {
                text(c, line.toString(), x, y, size, color, face);
                y += size * 1.32f;
                line.setLength(0);
            }
            if (line.length() > 0) line.append(' ');
            line.append(word);
        }
        text(c, line.toString(), x, y, size, color, face);
        return y + size * 1.32f;
    }
}
