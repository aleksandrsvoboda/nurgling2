package nurgling.conf;

import nurgling.NConfig;
import nurgling.NUI;
import nurgling.NUtils;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;


public class NCarrierProp implements JConf
{
    final private String username;
    final private String chrid;
    public String object = null;
    // Gap kept between a placed object and its neighbours, in world units (11 = one tile)
    public int spread = 0;
    // Picked icon buttons: LiftKinds ids and "seen:<res name>" entries. Empty = only the typed text decides
    public ArrayList<String> kinds = new ArrayList<>();


    public NCarrierProp(String username, String chrid) {
        this.username = username;
        this.chrid = chrid;
    }

    public NCarrierProp(HashMap<String, Object> values)
    {
        chrid = (String) values.get("chrid");
        username = (String) values.get("username");
        if (values.get("object") != null)
            object = (String) values.get("object");
        if (values.get("spread") != null)
            spread = ((Number) values.get("spread")).intValue();
        if (values.get("kinds") instanceof java.util.List<?>)
            for (Object o : (java.util.List<?>) values.get("kinds"))
                if (o instanceof String)
                    kinds.add((String) o);
    }

    public static void set(NCarrierProp prop)
    {
        ArrayList<NCarrierProp> carrierProps = ((ArrayList<NCarrierProp>) NConfig.get(NConfig.Key.carrierprop));
        if (carrierProps != null)
        {
            for (Iterator<NCarrierProp> i = carrierProps.iterator(); i.hasNext(); )
            {
                NCarrierProp oldprop = i.next();
                if(oldprop.username.equals(prop.username) && oldprop.chrid.equals(prop.chrid))
                {
                    i.remove();
                    break;
                }
            }

        }
        else
        {
            carrierProps = new ArrayList<>();
        }
        carrierProps.add(prop);
        NConfig.set(NConfig.Key.carrierprop, carrierProps);
    }

    @Override
    public String toString()
    {
        return "NCarrierProp[" + username + "|" + chrid + "]";
    }

    @Override
    public JSONObject toJson()
    {
        JSONObject jcarrier = new JSONObject();
        jcarrier.put("type", "NCarrierProp");
        jcarrier.put("username", username);
        jcarrier.put("chrid", chrid);
        jcarrier.put("object", object);
        jcarrier.put("spread", spread);
        jcarrier.put("kinds", new org.json.JSONArray(kinds));
        return jcarrier;
    }

    public static NCarrierProp get(NUI.NSessInfo sessInfo)
    {
        if (sessInfo == null || NUtils.getGameUI() == null || NUtils.getGameUI().getCharInfo() == null)
            return null;
        String chrid = NUtils.getGameUI().getCharInfo().chrid;
        ArrayList<NCarrierProp> carrierProps = ((ArrayList<NCarrierProp>) NConfig.get(NConfig.Key.carrierprop));
        if (carrierProps == null)
            carrierProps = new ArrayList<>();
        for (NCarrierProp prop : carrierProps)
        {
            if (prop.username.equals(sessInfo.username) && prop.chrid.equals(chrid))
            {
                return prop;
            }
        }
        return new NCarrierProp(sessInfo.username, chrid);
    }
}
