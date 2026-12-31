/*
 * dex2jar - Tools to work with android .dex and java .class files
 * Copyright (c) 2009-2013 Panxiaobo and contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file except in compliance
 * with the License. You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 *
 * Modified for CosmiStream (2027): live values in a SparseFrame, sets of registers as bit sets.
 */
package com.googlecode.dex2jar.ir.ts;

import com.googlecode.dex2jar.ir.stmt.AssignStmt;
import com.googlecode.dex2jar.ir.IrMethod;
import com.googlecode.dex2jar.ir.expr.Local;
import com.googlecode.dex2jar.ir.expr.RefExpr;
import com.googlecode.dex2jar.ir.expr.Value.VT;
import com.googlecode.dex2jar.ir.expr.Value;
import com.googlecode.dex2jar.ir.stmt.Stmt.ST;
import com.googlecode.dex2jar.ir.stmt.Stmt;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * <ol>
 * <li>Share same reg between locals with same type.</li>
 * <li>@This always assign as 0, and not share with others.</li>
 * <li>long/double tasks two index</li>
 * </ol>
 *
 * Takes the place of dex2jar's class of this name in the converter process, for the reason given in
 * {@link UnSSATransformer}, and gives the same code.
 *
 * @author bob
 */
public class Ir2JRegAssignTransformer implements Transformer {

    public static class Reg {

        /** The place among all regs; the sets below hold these. */
        final int index;

        final BitSet excludes = new BitSet();

        final BitSet prefers = new BitSet(0);

        /** The sizes of the sets, for sorting. */
        int excludeCount;

        int preferCount;

        int reg = -1;

        public char type;

        Reg(int index) {
            this.index = index;
        }

    }

    private static final Comparator<Reg> ORDER_REG_ASSIGN_BY_PREFERRED_SIZE_DESC = (o1, o2) -> {
        int x = o2.preferCount - o1.preferCount;
        if (x == 0) {
            x = o2.excludeCount - o1.excludeCount;
        }
        return x;
    };

    private Reg[] genGraph(IrMethod method, final Reg[] regs) {
        Reg[] args;
        if (method.isStatic) {
            args = new Reg[method.args.length];
        } else {
            args = new Reg[method.args.length + 1];
        }

        Set<Stmt> tos = new HashSet<>();
        for (Stmt stmt : method.stmts) {
            if (stmt.st == ST.ASSIGN || stmt.st == ST.IDENTITY) {
                if (stmt.getOp1().vt == VT.LOCAL) {
                    Local left = (Local) stmt.getOp1();
                    Value op2 = stmt.getOp2();
                    int idx = left.lsIndex;
                    Reg leftReg = regs[idx];

                    // a new local can't effect next value live in next frame
                    Cfg.collectTos(stmt, tos);
                    for (Stmt next : tos) {
                        @SuppressWarnings("unchecked")
                        SparseFrame<Live> frame = (SparseFrame<Live>) next.frame;
                        if (frame == null) {
                            continue;
                        }
                        for (int i = 0; i < frame.size; i++) {
                            if (frame.locals[i] != idx && frame.value(i).used) {
                                leftReg.excludes.set(frame.locals[i]);
                                regs[frame.locals[i]].excludes.set(idx);
                            }
                        }
                    }
                    tos.clear();

                    // Preferred same reg can save load-store
                    if (op2.vt == VT.LOCAL) {
                        Reg rightReg = regs[((Local) op2).lsIndex];
                        leftReg.prefers.set(rightReg.index);
                        rightReg.prefers.set(leftReg.index);
                    }

                    // record @this @parameter_x
                    if (op2.vt == VT.THIS_REF) {
                        args[0] = leftReg;
                    } else if (op2.vt == VT.PARAMETER_REF) {
                        RefExpr refExpr = (RefExpr) op2;
                        if (method.isStatic) {
                            args[refExpr.parameterIndex] = leftReg;
                        } else {
                            args[refExpr.parameterIndex + 1] = leftReg;
                        }
                    }
                }
            }
        }
        // remove the link between itself
        for (Reg reg : regs) {
            reg.excludes.clear(reg.index);
            reg.prefers.clear(reg.index);
        }
        return args;
    }

    Map<Character, List<Reg>> groupAndCleanUpByType(Reg[] regs) {
        Map<Character, List<Reg>> groups = new HashMap<>();
        Map<Character, BitSet> sameType = new HashMap<>();
        for (Reg reg : regs) {
            sameType.computeIfAbsent(reg.type, k -> new BitSet()).set(reg.index);
        }
        for (Reg reg : regs) {
            char simpleType = reg.type;
            List<Reg> group = groups.computeIfAbsent(simpleType, k -> new ArrayList<>());
            group.add(reg);

            reg.excludes.and(sameType.get(simpleType));
            reg.prefers.and(sameType.get(simpleType));
            reg.excludeCount = reg.excludes.cardinality();
            reg.preferCount = reg.prefers.cardinality();
        }
        return groups;
    }

    private void initExcludeColor(BitSet excludeColor, Reg as, Reg[] regs) {
        excludeColor.clear();
        for (int i = as.excludes.nextSetBit(0); i >= 0; i = as.excludes.nextSetBit(i + 1)) {
            Reg ex = regs[i];
            if (ex.reg >= 0) {
                excludeColor.set(ex.reg);
                if (ex.type == 'J' || ex.type == 'D') {
                    excludeColor.set(ex.reg + 1);
                }
            }
        }
    }

    private void initSuggestColor(BitSet suggestColor, Reg as, Reg[] regs) {
        suggestColor.clear();
        for (int i = as.prefers.nextSetBit(0); i >= 0; i = as.prefers.nextSetBit(i + 1)) {
            Reg ex = regs[i];
            if (ex.reg >= 0) {
                suggestColor.set(ex.reg);
            }
        }
    }

    @Override
    public void transform(IrMethod method) {
        if (method.locals.isEmpty()) {
            return;
        }
        new Liveness(method).analyze();

        // init regs
        int maxLocalSize = method.locals.size();
        final Reg[] regs = new Reg[maxLocalSize];
        for (Local local : method.locals) {
            Reg reg = new Reg(local.lsIndex);
            char type = local.valueType.charAt(0);
            if (type == '[') {
                type = 'L';
            }
            reg.type = type;
            local.tag = reg;
            regs[local.lsIndex] = reg;
        }

        // gen graph
        Reg[] args = genGraph(method, regs);

        // fix up the graph, make sure @this is not share index with others
        if (!method.isStatic) {
            Reg atThis = args[0];
            for (Reg reg : regs) {
                if (reg == atThis) {
                    continue;
                }
                reg.excludes.set(atThis.index);
                atThis.excludes.set(reg.index);
            }
        }

        { // assgin @this, @parameter_x from index 0
            int i = 0;
            int index = 0;
            if (!method.isStatic) {
                args[i++].reg = index++;
            }
            for (int j = 0; j < method.args.length; j++) {
                Reg reg = args[i++];
                String type = method.args[j];
                if (reg == null) {
                    index++;
                } else {
                    reg.reg = index++;
                }
                if ("J".equals(type) || "D".equals(type)) {
                    index++;
                }
            }
        }

        Map<Character, List<Reg>> groups = groupAndCleanUpByType(regs);
        // type each group
        BitSet excludeColor = new BitSet();
        BitSet suggestColor = new BitSet();
        BitSet globalExcludes = new BitSet();
        BitSet usedInOneType = new BitSet();
        for (Map.Entry<Character, List<Reg>> e : groups.entrySet()) {
            List<Reg> assigns = e.getValue();
            assigns.sort(ORDER_REG_ASSIGN_BY_PREFERRED_SIZE_DESC);
            char type = e.getKey();
            boolean doubleOrLong = type == 'J' || type == 'D';
            for (Reg as : assigns) {
                if (as.reg < 0) { // need color

                    initExcludeColor(excludeColor, as, regs);
                    excludeParameters(excludeColor, args, type);

                    excludeColor.or(globalExcludes); // exclude index used by other types

                    initSuggestColor(suggestColor, as, regs);

                    // first find a preferred color
                    for (int i = suggestColor.nextSetBit(0); i >= 0; i = suggestColor.nextSetBit(i + 1)) {
                        if (doubleOrLong) { // need 2
                            if (!excludeColor.get(i) && !excludeColor.get(i + 1)) {
                                as.reg = i;
                                break;
                            }
                        } else {
                            if (!excludeColor.get(i)) {
                                as.reg = i;
                                break;
                            }
                        }
                    }
                    if (as.reg < 0) {
                        if (doubleOrLong) {
                            int reg = -1;
                            do {
                                reg++;
                                reg = excludeColor.nextClearBit(reg);
                            } while (excludeColor.get(reg + 1));
                            as.reg = reg;
                        } else {
                            as.reg = excludeColor.nextClearBit(0);
                        }
                    }
                }
                usedInOneType.set(as.reg);
                if (doubleOrLong) {
                    usedInOneType.set(as.reg + 1);
                }
            }
            globalExcludes.or(usedInOneType);
            usedInOneType.clear();
        }

        for (Local local : method.locals) {
            Reg as = (Reg) local.tag;
            local.lsIndex = as.reg;
            local.tag = null;
        }
        for (Stmt stmt : method.stmts) {
            stmt.frame = null;
        }
    }

    private void excludeParameters(BitSet excludeColor, Reg[] args, char type) {
        for (Reg arg : args) {
            if (arg.type != type) {
                excludeColor.set(arg.reg);
                if (arg.type == 'J' || arg.type == 'D') {
                    excludeColor.set(arg.reg + 1);
                }
            }
        }
    }

    /** The value of a local before a statement. */
    private static final class Live {

        boolean used;

        Live parent;

        List<Live> otherParents;

    }

    /** Finds which locals are still needed before each statement (dex2jar's SimpleLiveAnalyze). */
    private static final class Liveness implements Cfg.FrameVisitor<SparseFrame<Live>>, Cfg.TravelCallBack {

        private final IrMethod method;

        private List<Live> values = new ArrayList<>();

        private SparseFrame<Live> current;

        Liveness(IrMethod method) {
            this.method = method;
        }

        void analyze() {
            int index = 0;
            for (Local local : method.locals) {
                local.lsIndex = index++;
            }
            Cfg.createCFG(method);
            Cfg.dfs(method.stmts, this);

            // what a used value comes from is used too
            ArrayDeque<Live> queue = new ArrayDeque<>();
            for (Live v : values) {
                if (v.used) {
                    queue.add(v);
                }
            }
            values = null;
            while (!queue.isEmpty()) {
                Live v = queue.poll();
                use(v.parent, queue);
                if (v.otherParents != null) {
                    for (Live p : v.otherParents) {
                        use(p, queue);
                    }
                }
            }
        }

        private static void use(Live v, ArrayDeque<Live> queue) {
            if (v != null && !v.used) {
                v.used = true;
                queue.add(v);
            }
        }

        @Override
        public SparseFrame<Live> initFirstFrame(Stmt first) {
            return new SparseFrame<>(0);
        }

        @Override
        public SparseFrame<Live> exec(SparseFrame<Live> frame, Stmt stmt) {
            current = frame;
            try {
                Cfg.travel(stmt, this, false);
            } catch (Exception ex) {
                throw new RuntimeException("fail exe " + stmt, ex);
            }
            SparseFrame<Live> after = current;
            current = null;
            return after;
        }

        @Override
        public Local onAssign(Local local, AssignStmt as) {
            Live v = new Live();
            v.used = true;
            values.add(v);
            current = current.with(local.lsIndex, v);
            return local;
        }

        @Override
        public Local onUse(Local local) {
            Live v = current.get(local.lsIndex);
            if (v != null) {
                v.used = true;
            }
            return local;
        }

        @Override
        public SparseFrame<Live> merge(SparseFrame<Live> src, SparseFrame<Live> dist, Stmt from, Stmt to) {
            if (dist == null) {
                dist = new SparseFrame<>(src.size);
                for (int i = 0; i < src.size; i++) {
                    Live v = new Live();
                    values.add(v);
                    v.parent = src.value(i);
                    dist.append(src.locals[i], v);
                }
                return dist;
            }
            for (int i = 0, j = 0; i < src.size && j < dist.size; ) {
                int a = src.locals[i];
                int b = dist.locals[j];
                if (a < b) {
                    i++;
                } else if (a > b) {
                    j++;
                } else {
                    Live v = dist.value(j++);
                    if (v.otherParents == null) {
                        v.otherParents = new ArrayList<>(3);
                    }
                    v.otherParents.add(src.value(i++));
                }
            }
            return dist;
        }

    }

}
