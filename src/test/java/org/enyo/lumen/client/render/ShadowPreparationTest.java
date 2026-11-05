package org.enyo.lumen.client.render;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ShadowPreparationTest {
    @Test void onlyUnchangedOwnerWithinOneShadowOperationCanReuse(){
        var cache=new ShadowPreparation();var owner=new Object();
        assertFalse(cache.reusable(owner,5));cache.prepared(owner,5);
        assertTrue(cache.reusable(owner,5));
        assertFalse(cache.reusable(owner,6),"mesh/sort/region invalidation");
        assertFalse(cache.reusable(new Object(),5),"world or renderer replacement");
        cache.finish();assertFalse(cache.reusable(owner,5),"next frame and failed operation must rebuild");
    }
}
