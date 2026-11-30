
package com.delivery.agents.base;

import com.delivery.domain.enums.AgentType;
import com.delivery.infrastructure.jade.AgentDirectoryService;
import jade.core.AID;
import jade.core.Agent;
import jade.domain.FIPAException;

import java.util.List;

/**
 * Общая базовая точка для агентов системы доставки.
 *
 * Определяет единый жизненный цикл агентов
 * и предоставляет общие инфраструктурные операции.
 */
public abstract class AbstractDeliveryAgent extends Agent {

    private final AgentDirectoryService directoryService =
            new AgentDirectoryService();

    private boolean registeredInDirectory = false;

    @Override
    protected void setup() {
        System.out.println("[JADE] Agent started: " + getLocalName());

        try {
            onStart();

            System.out.println(
                    "[JADE] Agent initialized: " + getLocalName()
            );

        } catch (Exception exception) {
            System.err.println(
                    "[JADE] Initialization error in agent: " + getLocalName()
            );
            exception.printStackTrace();
            doDelete();
        }
    }

    /**
     * Получает обязательный аргумент, переданный при создании агента.
     *
     * @param expectedType ожидаемый класс аргумента
     * @param <T> тип аргумента
     * @return переданный объект
     */
    protected final <T> T getRequiredArgument(Class<T> expectedType) {
        Object[] arguments = getArguments();

        if (arguments == null || arguments.length == 0) {
            throw new IllegalArgumentException(
                    "Не переданы аргументы агенту: " + getLocalName()
            );
        }

        Object argument = arguments[0];

        if (!expectedType.isInstance(argument)) {
            throw new IllegalArgumentException(
                    "Агенту " + getLocalName()
                            + " передан неверный тип аргумента. Ожидался: "
                            + expectedType.getSimpleName()
            );
        }

        return expectedType.cast(argument);
    }

    protected final void registerInDirectory(AgentType type)
            throws FIPAException {
        directoryService.register(this, type);
        registeredInDirectory = true;
    }

    protected final List<AID> findAgents(AgentType type)
            throws FIPAException {
        return directoryService.search(this, type);
    }

    protected abstract void onStart() throws Exception;

    @Override
    protected void takeDown() {
        if (registeredInDirectory) {
            try {
                directoryService.deregister(this);
            } catch (FIPAException exception) {
                System.err.println(
                        "[DF] Failed to deregister agent: " + getLocalName()
                );
                exception.printStackTrace();
            }
        }

        System.out.println("[JADE] Agent stopped: " + getLocalName());
    }
}
