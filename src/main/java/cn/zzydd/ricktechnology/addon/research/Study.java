package cn.zzydd.ricktechnology.addon.research;

import net.minecraft.nbt.CompoundTag;

/** Three once-only milestones pay into one pool. Two bits per row, 0 unassigned, 1 left, 2 right. */
public record Study(int earned,int choices,int usedFree,boolean automatic) {
    public static final Study EMPTY=new Study(0,0,0,true);
    public static final int RETURN=1, LAB=2, SURVEY=4;

    /** Only a successful expedition settlement can submit a survey. Citadel customs is not home. */
    public static int returnAwards(boolean home,boolean surveyed){
        return (home?RETURN:0)|(surveyed?SURVEY:0);
    }

    public static Study read(CompoundTag tag){
        int mask=tag.getInt("earned")&7, bits=0, available=Integer.bitCount(mask);
        // An out-of-range choice never grants a fourth point or access to the other branch.
        for(int shift=0;shift<6 && available>0;shift+=2){
            int value=(tag.getInt("choices")>>shift)&3;
            if(value==1||value==2){bits|=value<<shift;available--;}
        }
        // Trial 42/43 always wrote gate, even with unrestricted doors. Retire that row once,
        // keeping the earned point and the other two choices. Never choose a new skill for a player.
        boolean legacy=tag.contains("gate");
        return new Study(mask,legacy?bits&~3:bits,tag.getInt("usedFree")&(legacy?6:7),!tag.getBoolean("disabled"));
    }
    public void write(CompoundTag tag){
        tag.putInt("earned",earned);tag.putInt("choices",choices);
        tag.putInt("usedFree",usedFree);tag.remove("gate");tag.putBoolean("disabled",!automatic);
    }
    public int choice(int row){return row>=0&&row<3?(choices>>(row*2))&3:0;}
    public int total(){return Integer.bitCount(earned);}
    public int points(){return total()-Integer.bitCount(choices);}
    public boolean free(int row){return (usedFree&(1<<row))==0;}
    public Study earn(int source){return new Study(earned|source,choices,usedFree,automatic);}
    public boolean has(int source){return (earned&source)!=0;}
    public Study toggle(){
        return choice(1)==1?new Study(earned,choices,usedFree,!automatic):this;
    }
    public Study choose(int row,int side){
        if(row<0||row>2||side<0||side>2||choice(row)==side)return this;
        if(choice(row)==0 && points()==0)return this;
        int mask=3<<(2*row);
        int updated=(choices&~mask)|(side<<(2*row));
        return new Study(earned,updated,choice(row)==0?usedFree:usedFree|(1<<row),automatic);
    }
}
