package org.enyo.lumen.client.render;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class SharedResourcePoolTest {
    @Test void finalOwnerReleasesAndReleasedLeasesAreIdempotent(){
        var allocations=new AtomicInteger();var disposals=new AtomicInteger();
        var pool=new SharedResourcePool<String,Object>(value->disposals.incrementAndGet());
        var first=pool.acquire("a",()->{allocations.incrementAndGet();return new Object();});
        var second=pool.acquire("a",()->{fail("Duplicate allocation");return null;});
        assertSame(first.value(),second.value());assertEquals(1,allocations.get());
        first.close();first.close();assertEquals(0,disposals.get());assertEquals(1,pool.size());
        assertThrows(IllegalStateException.class,first::value);second.close();assertEquals(1,disposals.get());assertEquals(0,pool.size());
        var third=pool.acquire("a",Object::new);third.close();assertEquals(2,disposals.get());
    }
    @Test void failedAllocationDoesNotPoisonPool(){
        var pool=new SharedResourcePool<String,Object>(value->{});
        assertThrows(IllegalStateException.class,()->pool.acquire("a",()->{throw new IllegalStateException();}));
        assertEquals(0,pool.size());try(var lease=pool.acquire("a",Object::new)){assertNotNull(lease.value());}
    }
}
