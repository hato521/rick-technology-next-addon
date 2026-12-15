package cn.zzydd.ricktechnology.addon.testing;
import org.spongepowered.asm.service.*;
import java.util.*;
public final class TestProperties implements IGlobalPropertyService {
    private static final Map<IPropertyKey,Object> VALUES=new HashMap<>();
    private record Key(String name) implements IPropertyKey {}
    public IPropertyKey resolveKey(String name){return new Key(name);}
    @SuppressWarnings("unchecked") public <T>T getProperty(IPropertyKey key){return (T)VALUES.get(key);}
    public void setProperty(IPropertyKey key,Object value){VALUES.put(key,value);}
    public <T>T getProperty(IPropertyKey key,T fallback){T value=getProperty(key);return value==null?fallback:value;}
    public String getPropertyString(IPropertyKey key,String fallback){Object value=VALUES.get(key);return value==null?fallback:value.toString();}
}
