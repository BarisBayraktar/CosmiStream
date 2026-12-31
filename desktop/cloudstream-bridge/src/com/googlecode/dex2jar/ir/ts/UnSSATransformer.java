/*
 * dex2jar - Tools to work with android .dex and java .class files
 * Copyright (c) 2009-2013 Panxiaobo and contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file except in compliance
 * with the License. You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 *
 * Modified for CosmiStream (2027): the live values before a statement are kept as a sorted list of those that exist
 * instead of an array with a place for every local of the method, and interference as bit sets.
 */
package com.googlecode.dex2jar.ir.ts;

import com.googlecode.dex2jar.ir.IrMethod;
import com.googlecode.dex2jar.ir.expr.Local;
import com.googlecode.dex2jar.ir.expr.Value;
import com.googlecode.dex2jar.ir.expr.Value.VT;
import com.googlecode.dex2jar.ir.stmt.AssignStmt;
import com.googlecode.dex2jar.ir.stmt.JumpStmt;
import com.googlecode.dex2jar.ir.stmt.LabelStmt;
import com.googlecode.dex2jar.ir.stmt.Stmt;
import com.googlecode.dex2jar.ir.stmt.Stmt.ST;
import com.googlecode.dex2jar.ir.stmt.StmtList;
import com.googlecode.dex2jar.ir.stmt.Stmts;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Removes phi expressions: adds {@code a = x} on each way into their label. Takes the place of dex2jar's class of this
 * name in the converter process (its jar comes first on the class path there) and gives the same code.
 *
 * <p>Obfuscated plugins carry a method with thousands of locals and statements. The original keeps an array of all
 * locals for each statement, about 98% of it empty: hundreds of megabytes, and most of the conversion's time.
 */
public class UnSSATransformer implements Transformer {

  @Override
  public void transform(IrMethod method) {
    if (method.phiLabels == null || method.phiLabels.isEmpty()) return;

    // dex2jar issue 186: a Nop between two labels that both have phis, or an assignment for the second would be
    // inserted before the ones fixPhi adds for the first.
    for (LabelStmt phiLabel : method.phiLabels) {
      Stmt next = phiLabel.getNext();
      if (next.st == ST.LABEL) {
        LabelStmt label = (LabelStmt) next;
        if (label.phis != null && !label.phis.isEmpty()) method.stmts.insertAfter(phiLabel, Stmts.nNop());
      }
    }

    new Liveness(method).analyze();
    Interference regs = new Interference(method);
    regs.build();
    fixPhi(method, regs);
    insertAssigns(method);

    for (Local local : method.locals) local.tag = null;
    for (Stmt stmt : method.stmts) stmt.frame = null;
    for (LabelStmt label : method.phiLabels) label.phis = null;
    method.phiLabels = null;
  }

  /**
   * When a phi's local and one of its sources live at the same time, assigning one to the other would change the
   * program: the phi gets a local of its own, copied to the old one after the label.
   */
  private static void fixPhi(IrMethod method, Interference regs) {
    for (LabelStmt label : method.phiLabels) {
      for (AssignStmt phi : label.phis) {
        Local a = (Local) phi.getOp1();
        boolean needsLocal = false;
        for (Value op : phi.getOp2().getOps()) {
          if (regs.excludes(a, (Local) op)) {
            needsLocal = true;
            break;
          }
        }
        if (!needsLocal) continue;
        Local fresh = (Local) a.clone();
        phi.op1 = fresh;
        regs.add(fresh);
        method.locals.add(fresh);
        Stmt copy = Stmts.nAssign(a, fresh);
        Stmt next = label.getNext();
        if (next != null && next.st == ST.IDENTITY && next.getOp2().vt == VT.EXCEPTION_REF) {
          method.stmts.insertAfter(next, copy); // a handler: after the exception reference
        } else {
          method.stmts.insertAfter(label, copy);
        }
        SparseFrame<Live> frame = (SparseFrame<Live>) label.frame;
        frame.get(a.lsIndex).local = fresh;
        for (int i = 0; i < frame.size; i++) {
          if (frame.value(i).used) regs.exclude(frame.value(i).local, fresh);
        }
      }
    }
  }

  private static void insertAssigns(IrMethod method) {
    List<AssignStmt> assigns = new ArrayList<>();
    for (LabelStmt label : method.phiLabels) {
      SparseFrame<Live> frame = (SparseFrame<Live>) label.frame;
      for (Stmt from : label.cfgFroms) {
        if (!from.visited) continue; // never reached
        for (AssignStmt phi : label.phis) {
          Local a = (Local) phi.getOp1();
          Local source = frame.get(a.lsIndex).sources.get(from);
          if (source != a) assigns.add(Stmts.nAssign(a, source));
        }
        insertAssigns(method.stmts, from, label, assigns);
        assigns.clear();
      }
    }
  }

  private static void insertAssigns(StmtList stmts, Stmt from, LabelStmt label, List<AssignStmt> assigns) {
    boolean before;
    if (from.exceptionHandlers != null && from.exceptionHandlers.contains(label)) {
      before = true;
    } else {
      switch (from.st) {
        case GOTO:
        case IF:
          before = ((JumpStmt) from).getTarget().equals(label);
          break;
        case TABLE_SWITCH:
        case LOOKUP_SWITCH:
          before = true;
          break;
        default:
          before = false;
          break;
      }
    }
    for (AssignStmt as : assigns) {
      if (before) stmts.insertBefore(from, as);
      else stmts.insertAfter(from, as);
    }
  }

  /** Which locals live at the same time, by a number kept in {@link Local#tag}. */
  private static final class Interference {
    private final IrMethod method;
    private final List<BitSet> excludes = new ArrayList<>();

    Interference(IrMethod method) { this.method = method; }

    void add(Local local) {
      local.tag = excludes.size();
      excludes.add(new BitSet());
    }

    boolean excludes(Local a, Local b) { return excludes.get((Integer) a.tag).get((Integer) b.tag); }

    void exclude(Local a, Local b) {
      int x = (Integer) a.tag, y = (Integer) b.tag;
      excludes.get(x).set(y);
      excludes.get(y).set(x);
    }

    void build() {
      for (Local local : method.locals) add(local);
      Set<Stmt> tos = new HashSet<>();
      Set<Integer> skip = new HashSet<>();
      for (Stmt stmt : method.stmts) {
        if ((stmt.st == ST.ASSIGN || stmt.st == ST.IDENTITY) && stmt.getOp1().vt == VT.LOCAL) {
          Local to = (Local) stmt.getOp1();
          Cfg.collectTos(stmt, tos);
          for (Stmt target : tos) {
            SparseFrame<Live> frame = (SparseFrame<Live>) target.frame;
            if (frame == null) continue;
            skip.clear(); // this local and the target's phis
            skip.add(to.lsIndex);
            if (target.st == ST.LABEL && ((LabelStmt) target).phis != null) {
              for (AssignStmt phi : ((LabelStmt) target).phis) skip.add(((Local) phi.getOp1()).lsIndex);
            }
            for (int i = 0; i < frame.size; i++) {
              if (frame.value(i).used && !skip.contains(frame.locals[i])) exclude(to, frame.value(i).local);
            }
          }
          tos.clear();
        } else if (stmt.st == ST.LABEL) {
          LabelStmt label = (LabelStmt) stmt;
          SparseFrame<Live> frame = (SparseFrame<Live>) label.frame; // null: a dead exception handler (dex2jar issue 477)
          if (label.phis == null || frame == null) continue;
          for (AssignStmt phi : label.phis) {
            Local a = (Local) phi.getOp1();
            for (int i = 0; i < frame.size; i++) {
              if (frame.value(i).used) exclude(a, frame.value(i).local);
            }
          }
        }
      }
    }
  }

  /** The value of a local before a statement. */
  private static final class Live {
    int hops;
    Local local;
    boolean used;
    Live parent;
    List<Live> otherParents;
    /** For a phi's local: which local it comes from, by the statement before. */
    Map<Stmt, Local> sources;
  }

  private static final class Liveness implements Cfg.FrameVisitor<SparseFrame<Live>>, Cfg.TravelCallBack {
    private static final Comparator<Live> BY_HOPS = Comparator.comparingInt(v -> v.hops);

    private final IrMethod method;
    private List<Live> values = new ArrayList<>();
    private SparseFrame<Live> current;

    Liveness(IrMethod method) { this.method = method; }

    void analyze() {
      int index = 0;
      for (Local local : method.locals) local.lsIndex = index++;
      Cfg.createCFG(method);
      Cfg.dfs(method.stmts, this);
      markUsed();
    }

    /** What a used value comes from is used too. */
    private void markUsed() {
      ArrayDeque<Live> queue = new ArrayDeque<>();
      for (Live v : values) if (v.used) queue.add(v);
      while (!queue.isEmpty()) {
        Live v = queue.poll();
        use(v.parent, queue);
        if (v.otherParents != null) {
          for (Live p : v.otherParents) use(p, queue);
        }
      }
      for (Live v : values) {
        v.parent = null;
        v.otherParents = null;
      }
      values = null;
    }

    private static void use(Live v, ArrayDeque<Live> queue) {
      if (v == null || v.used) return;
      v.used = true;
      queue.add(v);
    }

    @Override
    public SparseFrame<Live> initFirstFrame(Stmt first) { return new SparseFrame<>(0); }

    @Override
    public SparseFrame<Live> exec(SparseFrame<Live> frame, Stmt stmt) {
      current = frame;
      try {
        Cfg.travel(stmt, this, false);
      } catch (Exception e) {
        throw new RuntimeException("fail exe " + stmt, e);
      }
      SparseFrame<Live> after = current;
      current = null;
      return after;
    }

    @Override
    public Local onAssign(Local local, AssignStmt as) {
      Live v = new Live();
      v.local = local;
      v.used = true;
      values.add(v);
      current = current.with(local.lsIndex, v);
      return local;
    }

    @Override
    public Local onUse(Local local) {
      current.get(local.lsIndex).used = true;
      return local;
    }

    @Override
    public SparseFrame<Live> merge(SparseFrame<Live> src, SparseFrame<Live> dist, Stmt from, Stmt to) {
      Map<Integer, AssignStmt> phis = Map.of();
      if (to.st == ST.LABEL && ((LabelStmt) to).phis != null) {
        phis = new HashMap<>();
        for (AssignStmt phi : ((LabelStmt) to).phis) phis.put(((Local) phi.getOp1()).lsIndex, phi);
      }
      boolean first = dist == null;
      if (first) {
        dist = new SparseFrame<>(src.size + phis.size());
        for (int i = 0; i < src.size; i++) {
          if (!phis.isEmpty() && phis.containsKey(src.locals[i])) continue;
          Live s = src.value(i), d = new Live();
          values.add(d);
          d.parent = s;
          d.hops = s.hops + 1;
          d.local = s.local;
          dist.append(src.locals[i], d);
        }
      } else {
        for (int i = 0, j = 0; i < src.size && j < dist.size; ) {
          int a = src.locals[i], b = dist.locals[j];
          if (a < b) {
            i++;
          } else if (a > b) {
            j++;
          } else {
            if (phis.isEmpty() || !phis.containsKey(a)) {
              Live d = dist.value(j);
              if (d.otherParents == null) d.otherParents = new ArrayList<>(3);
              d.otherParents.add(src.value(i));
            }
            i++;
            j++;
          }
        }
      }
      for (AssignStmt phi : phis.values()) {
        Local local = (Local) phi.getOp1();
        Live d;
        if (first) {
          d = new Live(); // not among the values: its sources are marked here
          d.local = local;
          d.sources = new HashMap<>();
          dist.put(local.lsIndex, d);
        } else {
          d = dist.get(local.lsIndex);
        }
        List<Live> candidates = new ArrayList<>();
        Live same = src.get(local.lsIndex);
        if (same != null) candidates.add(same);
        for (Value op : phi.getOp2().getOps()) {
          Live s = src.get(((Local) op).lsIndex);
          if (s != null) candidates.add(s);
        }
        candidates.sort(BY_HOPS);
        Live nearest = candidates.get(0);
        nearest.used = true;
        d.sources.put(from, nearest.local);
      }
      return dist;
    }
  }
}
