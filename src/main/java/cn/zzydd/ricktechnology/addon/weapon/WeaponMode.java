package cn.zzydd.ricktechnology.addon.weapon;

/** Shared persistence, menu and client mode definition. Existing numeric IDs never change. */
public enum WeaponMode {
    SINGLE("single"), LASER("laser"), BLAST("blast"), PORTAL("portal"), MORTY("morty");

    public static final int COUNT=values().length;
    private final String key;
    WeaponMode(String key){
        this.key=key;
        this.screenTexture=new net.minecraft.resources.ResourceLocation("rick_technology_addon","textures/gui/weapon_modes/"+key+".png");
    }
    private final net.minecraft.resources.ResourceLocation screenTexture;
    public net.minecraft.resources.ResourceLocation screenTexture(){return screenTexture;}
    public int id(){return ordinal();}
    public String translationKey(){return "gui.rick_technology_addon.weapon_"+key;}
    public static boolean valid(int id){return id>=0&&id<COUNT;}
    public static WeaponMode fromId(int id){return valid(id)?values()[id]:SINGLE;}
    public int nextId(){return step(id(),1,false);}
    public static int step(int currentId,int direction,boolean april){
        int size=april?COUNT:MORTY.id();
        if(currentId<0||currentId>=size)currentId=SINGLE.id();
        return Math.floorMod(currentId+(direction<0?-1:1),size);
    }
}
