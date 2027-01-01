package io.github.rootleaf.ui;

/** Deterministic pointer and motion tests; actual refresh rates require a display. */
public final class DockGestureTest {
    static int checks;
    static void check(boolean ok, String label) {
        checks++;
        if (!ok) throw new AssertionError(label);
    }

    private static void gestures() {
        DockGesture g = new DockGesture();
        for (int count : new int[]{2, 3, 4, 5}) {
            for (int i = 0; i < count; i++) {
                for (int j = 0; j < count; j++) {
                    int x = 45 + i*82, next = 45 + j*82;
                    g.begin(3, i, x, 32, 100);
                    check(g.move(3, j, x + 3, 31, 8) == i, "finger tremor retains origin");
                    check(g.move(3, j, next, 32, 8) == j, "drag across slots");
                    check(g.move(3, i, x, 33, 8) == i, "reverse during drag");
                    check(g.release(3, j, next, 32, 8, 132, 500) == j, "destination at release");
                    check(g.release(3, j, next, 32, 8, 134, 500) == -1, "once");
                    for (int reason=0; reason<4; reason++) {
                        g.begin(8, i, x, 32, 100);
                        if (reason == 0) g.move(7, j, next, 32, 8);
                        if (reason == 1) g.move(8, -1, -2, 32, 8);
                        if (reason == 2) g.move(8, i, x, 51, 8);
                        if (reason == 3) g.cancel();
                        check(!g.active(), "cancel");
                        check(g.release(8, j, next, 32, 8, 145, 500)==-1, "no commit after cancellation");
                    }
                }
            }
        }
        g.begin(0, 0, 20, 32, 100);
        check(g.release(0,0,20,32,8,600,500)==-1, "stationary long press");
        g.begin(0, 0, 20, 32, 100);
        check(g.release(0,2,130,32,8,800,500)==2, "deliberate drag after hold");
    }

    private static void geometry() {
        for (int count=2; count<=5; count++) {
            for (int w : new int[]{248,267,318,410,492,1000}) {
                check(DockGesture.hit(1,1,w,66,5,count,false)==-1, "round corner");
                check(DockGesture.hit(20,-1,w,66,5,count,false)==-1, "above bar");
                check(DockGesture.hit(w,32,w,66,5,count,false)==-1, "right edge");
                check(DockGesture.hit(Float.NaN,32,w,66,5,count,false)==-1, "nonfinite");
                for (int j=1; j<count; j++) {
                    int edge=5+(w-10)*j/count;
                    check(DockGesture.hit(edge,33,w,66,5,count,false)==j, "integer left edge");
                    check(DockGesture.hit(edge-.1f,33,w,66,5,count,false)==j-1, "pixel before edge");
                }
                int last=0;
                for (int x=0; x<w; x++) {
                    int left = DockGesture.hit(x,33,w,66,5,count,false);
                    int right = DockGesture.hit(x,33,w,66,5,count,true);
                    check(left>=last && left<=last+1 && left<count, "order");
                    check(right==count-1-left, "mirror");
                    last=left;
                }
                check(last==count-1, "all buttons reachable");
            }
        }
    }

    private static void springs() {
        for (int hz : new int[]{30,60,90,120,144}) {
            for (int frame=0; frame<16; frame++) {
                DockGesture.Spring s=new DockGesture.Spring();
                s.target=3;
                for (int i=0; i<frame; i++) s.step(1f/hz);
                float before=s.position, velocity=s.velocity;
                s.target=0;
                check(s.position==before && s.velocity==velocity, "preserve momentum");
                for (int i=0; i<hz/2; i++) {
                    s.step(1f/hz);
                    check(s.position>=-.05f && s.position<=3.05f, "bounded overshoot");
                }
                check(s.position==0 && s.velocity==0 && !s.step(1f/hz), "exactly idle");
            }
        }
        DockGesture.Spring fast=new DockGesture.Spring(), standard=new DockGesture.Spring();
        fast.target=standard.target=3;
        for (int j=0; j<12; j++) {
            fast.step(1f/120); fast.step(1f/120); standard.step(1f/60);
            check(Math.abs(fast.position-standard.position)<.0001f, "sample-rate independence");
        }
        check(!fast.step(.40f) && fast.position==3, "do not replay a delayed animation");
    }

    public static void main(String[] args) {
        gestures();
        geometry();
        springs();
        System.out.println("PASS " + checks + " synthetic dock assertions: pointer ownership, cancellation, RTL, reversal, long press and 30-144 Hz model");
    }
}
